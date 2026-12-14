package app.eddy.browser.userscripts

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches the user-script catalog. Mirrors BetterVia's repository: the same CDN JSON, the same fallback
 * ladder, and the last good response is kept on disk so the page still opens offline.
 */
class ScriptRepository(private val context: Context) {

    /** Parsed catalog plus where it came from and when it was fetched. */
    data class Catalog(val scripts: List<RepoScript>, val fetchedAt: Long, val fromCache: Boolean) {
        /** Category order as the JSON presents it, with "其他类" last because it is the catch-all. */
        val categories: List<String>
            get() = scripts.map { it.category }.distinct()
                .sortedWith(compareBy({ if (it == OTHER_CATEGORY) 1 else 0 }, { it }))

        fun inCategory(category: String): List<RepoScript> = scripts.filter { it.category == category }

        companion object { const val OTHER_CATEGORY = "其他类" }
    }

    private val cacheFile = File(File(context.filesDir, "userscripts").apply { mkdirs() }, "catalog.json")

    // jsDelivr first: raw.githubusercontent is frequently unreachable from mainland networks.
    private val sources = listOf(
        "https://cdn.jsdelivr.net/gh/JiGuroLGC/CDN/scripts.json",
        "https://raw.githubusercontent.com/JiGuroLGC/CDN/main/scripts.json",
        "https://raw.196104.xyz/scripts.json",
    )

    /**
     * Network first when [refresh], cache otherwise. A failed refresh still returns the cache, so the
     * screen shows content with [Catalog.fromCache] set instead of an error page.
     */
    suspend fun load(refresh: Boolean): Result<Catalog> = withContext(Dispatchers.IO) {
        if (!refresh) readCache()?.let { return@withContext Result.success(it) }
        var lastError: Throwable? = null
        for (source in sources) {
            try {
                val body = fetch(source)
                val parsed = parse(body)
                if (parsed.isEmpty()) error("empty catalog")
                cacheFile.writeText(body)
                return@withContext Result.success(Catalog(parsed, System.currentTimeMillis(), false))
            } catch (t: Throwable) {
                lastError = t
            }
        }
        readCache()?.let { return@withContext Result.success(it.copy(fromCache = true)) }
        Result.failure(lastError ?: IllegalStateException("no catalog"))
    }

    /** Body of a .user.js file. jsDelivr and raw GitHub are tried when the catalog's own link fails. */
    suspend fun scriptSource(url: String): String = withContext(Dispatchers.IO) {
        var last: Throwable? = null
        for (candidate in mirrorsFor(url)) {
            try {
                return@withContext fetch(candidate)
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: IllegalStateException("could not download $url")
    }

    /** GitHub blob links are rewritten to raw ones; greasyfork install links are kept as they are. */
    private fun mirrorsFor(url: String): List<String> {
        val out = ArrayList<String>(3)
        out.add(url)
        when {
            "github.com" in url && "/blob/" in url -> out.add(url.replace("github.com", "raw.githubusercontent.com").replace("/blob/", "/"))
            "raw.githubusercontent.com" in url -> out.add(url.replace("raw.githubusercontent.com", "cdn.jsdelivr.net").replace("/main/", "@main/").replace("/master/", "@master/"))
        }
        return out
    }

    private fun readCache(): Catalog? = runCatching {
        if (!cacheFile.isFile || cacheFile.length() == 0L) return null
        val scripts = parse(cacheFile.readText())
        if (scripts.isEmpty()) return null
        Catalog(scripts, cacheFile.lastModified(), true)
    }.getOrNull()

    private fun fetch(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Eddy/${android.os.Build.VERSION.RELEASE}")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code from $url")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /** Same shape BetterVia parses: {"scripts": [{id, names, descriptions, details, downloadUrls, category}]}. */
        fun parse(json: String): List<RepoScript> {
            val root = JSONObject(json)
            val array = root.optJSONArray("scripts") ?: return emptyList()
            val out = ArrayList<RepoScript>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val names = readLocaleMap(item.optJSONObject("names") ?: item.optJSONObject("name"))
                val descriptions = readLocaleMap(item.optJSONObject("descriptions") ?: item.optJSONObject("description"))
                val details = readLocaleMap(item.optJSONObject("details") ?: item.optJSONObject("detail"))
                val downloads = linkedMapOf<String, String>()
                item.optJSONObject("downloadUrls")?.let { map ->
                    map.keys().forEach { channel -> downloads[channel] = map.optString(channel) }
                }
                // Tolerate a catalog that ships a single url instead of channels.
                if (downloads.isEmpty()) item.optString("url").takeIf { it.isNotBlank() }?.let { downloads["default"] = it }
                val category = item.optString("category").takeIf { it.isNotBlank() } ?: Catalog.OTHER_CATEGORY
                out.add(RepoScript(id, names, descriptions, details, downloads, category))
            }
            return out
        }

        private fun readLocaleMap(obj: JSONObject?): Map<String, String> {
            if (obj == null) return emptyMap()
            val map = LinkedHashMap<String, String>()
            obj.keys().forEach { key -> map[key] = obj.optString(key) }
            return map
        }
    }
}
