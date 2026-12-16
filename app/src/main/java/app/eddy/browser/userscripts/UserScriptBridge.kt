package app.eddy.browser.userscripts

import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Carries `GM_xmlhttpRequest` out of the page.
 *
 * `addJavascriptInterface` publishes this object to the page's own JavaScript, not just to user scripts,
 * so every call is gated on a per-WebView token that is only ever written into the script preamble. A page
 * that guesses the object name still cannot make requests without the token.
 */
class UserScriptBridge(
    private val view: WebView,
    /** Returns the page's cookies for a URL, so a script's request carries the session it sees. */
    private val cookieProvider: ((String) -> String?)? = null,
) {

    /** Guards the JS interface: only sources injected with this token may issue requests. */
    val token = java.util.UUID.randomUUID().toString()

    /**
     * Name of the JS function that hands results back. It is derived from [token] by a one-way digest: the
     * name is visible on `window`, so it must not let page JavaScript recover the token it was built from.
     */
    val callbackName: String get() = "__eddyGmCb" + digestOf(token)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @JavascriptInterface
    fun request(auth: String, id: String, payload: String) {
        if (auth != token) return
        val req = GMPayload.parse(payload)
        if (req == null) {
            deliverAsync(id, errorResult("invalid request"))
            return
        }
        if (!isAllowed(req.url)) {
            deliverAsync(id, errorResult("blocked scheme: only http and https are allowed"))
            return
        }
        scope.launch {
            val result = runCatching { perform(req) }.getOrElse { errorResult(it.message ?: "request failed") }
            deliver(id, result)
        }
    }

    /** Posts a result from a non-suspending context, e.g. a validation failure inside the JS interface. */
    private fun deliverAsync(id: String, json: String) {
        scope.launch { deliver(id, json) }
    }

    /**
     * Native requests bypass the page's own CSP and the site's permissions, so only plain web schemes are
     * accepted. Without this a script could reach `file:`, `content:` or `javascript:` URLs that the page
     * itself is never allowed to open.
     */
    private fun isAllowed(url: String): Boolean {
        val scheme = url.substringBefore(':', "").lowercase()
        return scheme == "http" || scheme == "https"
    }

    /** Hands a result to the page. `evaluateJavascript` must run on the main thread. */
    private suspend fun deliver(id: String, json: String) {
        withContext(Dispatchers.Main) {
            runCatching {
                view.evaluateJavascript(
                    "window[${jsString(callbackName)}] && window[${jsString(callbackName)}](${jsString(id)},$json)",
                    null,
                )
            }
        }
    }

    private fun perform(req: GMPayload): String {
        val conn = (URL(req.url).openConnection() as HttpURLConnection).apply {
            requestMethod = req.method.uppercase()
            connectTimeout = if (req.timeout > 0) req.timeout else 20_000
            readTimeout = if (req.timeout > 0) req.timeout else 20_000
            instanceFollowRedirects = true
            req.headers.forEach { (k, v) -> setRequestProperty(k, v) }
            // A native request starts with no cookies, so a script calling its own site would look logged
            // out. Reuse the page's cookie jar unless the script set a Cookie header itself.
            if (req.headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                val cookies = runCatching { cookieProvider?.invoke(req.url) }.getOrNull()
                if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
            }
        }
        try {
            if (req.data.isNotEmpty() && req.method.uppercase() !in setOf("GET", "HEAD")) {
                doOutput = true
                conn.outputStream.use { it.write(req.data.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            // A script can point at a huge or endless response; cap what crosses back into the page.
            val text = stream?.bufferedReader()?.use { reader ->
                val builder = StringBuilder()
                val chunk = CharArray(16 * 1024)
                while (builder.length < MAX_BODY_CHARS) {
                    val read = reader.read(chunk)
                    if (read <= 0) break
                    builder.append(chunk, 0, minOf(read, MAX_BODY_CHARS - builder.length))
                }
                builder.toString()
            } ?: ""
            val headers = conn.headerFields.entries
                .filter { it.key != null }
                .joinToString("\r\n") { (k, v) -> "$k: ${v.joinToString(", ")}" }
            return JSONObject()
                .put("status", code)
                .put("statusText", conn.responseMessage ?: "")
                .put("responseText", text)
                .put("responseHeaders", headers)
                .put("finalUrl", conn.url.toString())
                .toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun errorResult(message: String): String =
        JSONObject().put("error", message).put("status", 0).toString()

    /** Cancels in-flight work when the tab that owns this bridge goes away. */
    fun dispose() {
        runCatching { scope.cancel() }
        runCatching { view.removeJavascriptInterface(NAME) }
    }

    companion object {
        const val NAME = "__eddyGm"

        /** Keeps one runaway response from exhausting the page's memory. */
        private const val MAX_BODY_CHARS = 8 * 1024 * 1024

        /** Hex SHA-256 of [value]; used to derive the callback name without exposing the token. */
        fun digestOf(value: String): String =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray())
                // Mask to unsigned: `%02x` on a Byte would keep the sign and break the name.
                .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

        fun attach(view: WebView, cookieProvider: ((String) -> String?)? = null): UserScriptBridge {
            val bridge = UserScriptBridge(view, cookieProvider)
            runCatching { view.addJavascriptInterface(bridge, NAME) }
            return bridge
        }
    }
}

/** Parsed `GM_xmlhttpRequest` details. */
data class GMPayload(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val data: String,
    val timeout: Int,
) {
    companion object {
        fun parse(json: String): GMPayload? = runCatching {
            val o = JSONObject(json)
            val url = o.optString("url").ifEmpty { return null }
            val headers = mutableMapOf<String, String>()
            o.optJSONObject("headers")?.let { h ->
                h.keys().forEach { key -> headers[key] = h.optString(key) }
            }
            GMPayload(
                method = o.optString("method", "GET").ifEmpty { "GET" },
                url = url,
                headers = headers,
                data = o.optString("data"),
                timeout = o.optInt("timeout", 0),
            )
        }.getOrNull()
    }
}

/** Quotes a Kotlin string as a JavaScript string literal. */
fun jsString(value: String): String {
    val sb = StringBuilder(value.length + 2)
    sb.append('"')
    for (c in value) {
        when (c) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\u2028' -> sb.append("\\u2028")
            '\u2029' -> sb.append("\\u2029")
            else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
        }
    }
    sb.append('"')
    return sb.toString()
}
