package app.eddy.browser.userscripts

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Installed user scripts, kept as one JSON file beside the script sources on disk. Room is avoided on
 * purpose: the script body is a large blob and the table would force another database migration.
 */
class UserScriptStore(private val context: Context) {

    private val dir = File(context.filesDir, "userscripts").apply { mkdirs() }
    private val indexFile = File(dir, "installed.json")

    private val _scripts = MutableStateFlow<List<InstalledScript>>(emptyList())

    /** Every installed script, newest first. */
    val scripts: StateFlow<List<InstalledScript>> = _scripts.asStateFlow()

    /** Scripts that are enabled and whose @match covers [url]; the injection engine reads this per navigation. */
    fun forUrl(url: String): List<InstalledScript> {
        if (url.isBlank()) return emptyList()
        return _scripts.value.filter { it.enabled && matches(it.matches, url) }
    }

    suspend fun load() = withContext(Dispatchers.IO) {
        _scripts.value = read()
    }

    /** Installs or replaces a script, deriving its name and matches from the metadata block. */
    suspend fun install(id: String, sourceUrl: String, code: String, fallbackName: String, fallbackDescription: String) {
        val meta = parseUserScriptMeta(code)
        val existing = _scripts.value.firstOrNull { it.id == id }
        val entry = InstalledScript(
            id = id,
            name = meta.name.takeIf { it.isNotBlank() && it != "User script" } ?: fallbackName,
            description = meta.description.takeIf { it.isNotBlank() } ?: fallbackDescription,
            code = code,
            sourceUrl = sourceUrl,
            enabled = existing?.enabled ?: true,
            installedAt = existing?.installedAt ?: System.currentTimeMillis(),
            matches = meta.matches,
            runAt = meta.runAt,
        )
        write(entry)
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        val current = _scripts.value.firstOrNull { it.id == id } ?: return
        write(current.copy(enabled = enabled))
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        persist(_scripts.value.filterNot { it.id == id })
    }

    private suspend fun write(entry: InstalledScript) = withContext(Dispatchers.IO) {
        val all = _scripts.value.filterNot { it.id == entry.id } + entry
        persist(all.sortedByDescending { it.installedAt })
    }

    private fun persist(all: List<InstalledScript>) {
        val array = JSONArray()
        all.forEach { s ->
            array.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("description", s.description)
                    put("code", s.code)
                    put("sourceUrl", s.sourceUrl)
                    put("enabled", s.enabled)
                    put("installedAt", s.installedAt)
                    put("matches", JSONArray(s.matches))
                    put("runAt", s.runAt)
                },
            )
        }
        val tmp = File(dir, "installed.json.tmp")
        tmp.writeText(JSONObject().put("scripts", array).toString())
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(tmp.readText())
            tmp.delete()
        }
        _scripts.value = all.sortedByDescending { it.installedAt }
    }

    private fun read(): List<InstalledScript> = runCatching {
        if (!indexFile.isFile || indexFile.length() == 0L) return emptyList()
        val array = JSONObject(indexFile.readText()).optJSONArray("scripts") ?: return emptyList()
        val out = ArrayList<InstalledScript>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val matchArray = o.optJSONArray("matches")
            val matches = buildList {
                if (matchArray != null) for (m in 0 until matchArray.length()) add(matchArray.optString(m))
            }
            out.add(
                InstalledScript(
                    id = id,
                    name = o.optString("name", "User script"),
                    description = o.optString("description"),
                    code = o.optString("code"),
                    sourceUrl = o.optString("sourceUrl"),
                    enabled = o.optBoolean("enabled", true),
                    installedAt = o.optLong("installedAt"),
                    matches = matches,
                    runAt = o.optString("runAt", InstalledScript.RUN_AT_END),
                ),
            )
        }
        out
    }.getOrDefault(emptyList())

    companion object {
        /**
         * Greasemonkey @match matching: `*` stands for any run of characters inside a host or path segment,
         * a leading `*.` keeps subdomains, and a scheme wildcard `*` also covers http and https.
         */
        fun matches(patterns: List<String>, url: String): Boolean {
            if (patterns.isEmpty()) return true
            return patterns.any { matchOne(it, url) }
        }

        private fun matchOne(pattern: String, url: String): Boolean {
            val p = pattern.trim()
            if (p.isEmpty()) return false
            if (p == "<all_urls>" || p == "*") return true
            val regex = buildRegex(p) ?: return false
            return regex.matches(url)
        }

        private fun buildRegex(pattern: String): Regex? {
            val parts = pattern.split("://", limit = 2)
            if (parts.size != 2) return null
            val (scheme, rest) = parts
            val hostAndPath = rest
            val hostPart = hostAndPath.substringBefore('/', "")
            val pathPart = hostAndPath.substringAfter('/', "")
            val schemeRegex = when (scheme) {
                "*" -> "https?"
                else -> Regex.escape(scheme)
            }
            val hostRegex = when {
                hostPart == "*" -> "[^/]+"
                hostPart.startsWith("*.") -> "([^/]+\\.)?" + Regex.escape(hostPart.removePrefix("*."))
                else -> Regex.escape(hostPart)
            }
            val pathRegex = pathPart.split("*").joinToString("[^?#]*") { Regex.escape(it) }
            val text = "^$schemeRegex://$hostRegex/$pathRegex$"
            return runCatching { Regex(text) }.getOrNull()
        }
    }
}

/** Wrapper that turns a stored script into the source injected into a page. */
object UserScriptEngine {
    /**
     * Wraps user code so that it cannot see the page's variables, gets the Greasemonkey globals, and can
     * report errors back through `console`. The IIFE is deliberate: top-level `let` in a page would clash.
     */
    fun wrap(script: InstalledScript, bridgeName: String? = null, token: String? = null): String = buildString {
        // Names must be valid JS identifiers and unique per script: hashCode() can be negative, and two
        // different ids can collide, so use the digest instead.
        val suffix = UserScriptBridge.digestOf(script.id).take(16)
        val binding = "eddyGm$suffix"
        append("(function(){try{\n")
        append("var unsafeWindow=window;\n")
        // The preamble returns the script's own GM_* bindings; destructuring them into this IIFE keeps two
        // scripts on the same page from overwriting each other's GM globals and storage namespace.
        append("var $binding=")
        append(GmApi.preamble(script, bridgeName, token))
        append(";\n")
        append("var GM_info=$binding.info, GM=$binding.api;\n")
        append("var GM_getValue=$binding.getValue, GM_setValue=$binding.setValue, GM_deleteValue=$binding.deleteValue;\n")
        append("var GM_listValues=$binding.listValues, GM_addStyle=$binding.addStyle, GM_log=$binding.log;\n")
        append("var GM_xmlhttpRequest=$binding.xmlhttpRequest;\n")
        // Everything is injected at document-start, so @run-at is honoured here: a script that expects the
        // DOM (document-end/idle) would otherwise query elements that do not exist yet and silently do nothing.
        // The deferred body gets a name unique to this script so it cannot collide with a script's own globals.
        val body = "__eddyRun$suffix"
        val gated = when (script.runAt) {
            InstalledScript.RUN_AT_END -> "if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',$body,{once:true});}else{$body();}"
            InstalledScript.RUN_AT_IDLE -> "if(document.readyState==='complete'){setTimeout($body,0);}else{window.addEventListener('load',$body,{once:true});}"
            else -> null
        }
        if (gated != null) append("function $body(){\n")
        append(script.code)
        append("\n")
        if (gated != null) append("}\n$gated\n")
        append("}catch(e){console.error('[Eddy userscript] '+${js(script.name)},e);}})();")
    }

    private fun js(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ") + "\""
}
