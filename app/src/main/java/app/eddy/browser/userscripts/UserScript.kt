package app.eddy.browser.userscripts

import java.util.Locale

/**
 * A user script listed by the remote catalog that BetterVia uses. Every text field is kept in all the
 * languages the catalog ships (zh-CN, zh-TW, en) and resolved against the device locale on read.
 */
data class RepoScript(
    val id: String,
    val names: Map<String, String>,
    val descriptions: Map<String, String>,
    val details: Map<String, String>,
    /** Channel label ("渠道1"…) to script URL; the catalog offers several mirrors per script. */
    val downloads: Map<String, String>,
    val category: String,
) {
    fun name(tag: String): String = pick(names, tag)
    fun description(tag: String): String = pick(descriptions, tag)
    fun detail(tag: String): String = pick(details, tag)

    /** First usable channel; the catalog orders them by reliability. */
    val primaryUrl: String? get() = downloads.values.firstOrNull { it.isNotBlank() }

    private fun pick(map: Map<String, String>, tag: String): String =
        map[tag]?.takeIf { it.isNotBlank() }
            ?: map["zh-CN"]?.takeIf { it.isNotBlank() }
            ?: map.values.firstOrNull { it.isNotBlank() }
            ?: ""
}

/** A script the user installed: its source is kept on disk so it survives restarts and catalog changes. */
data class InstalledScript(
    val id: String,
    val name: String,
    val description: String,
    val code: String,
    val sourceUrl: String,
    val enabled: Boolean,
    val installedAt: Long,
    /** Pages the script runs on, taken from its metadata block. Empty means every page. */
    val matches: List<String>,
    /** document-start, document-end or document-idle. */
    val runAt: String,
) {
    val runAtStart: Boolean get() = runAt == RUN_AT_START

    companion object {
        const val RUN_AT_START = "document-start"
        const val RUN_AT_END = "document-end"
        const val RUN_AT_IDLE = "document-idle"
    }
}

/** The catalog's language tag for the device locale, matching the keys the JSON uses. */
fun catalogLanguageTag(): String {
    val locale = Locale.getDefault()
    if (locale.language != "zh") return "en"
    val traditional = locale.country in setOf("TW", "HK", "MO") || locale.script == "Hant"
    return if (traditional) "zh-TW" else "zh-CN"
}

/** Greasemonkey metadata block: `// ==UserScript==` … `// ==/UserScript==`. */
private val META_BLOCK = Regex("==UserScript==(.*?)==/UserScript==", RegexOption.DOT_MATCHES_ALL)
private val META_LINE = Regex("^\\s*//\\s*@([\\w:-]+)\\s*(.*)$", RegexOption.MULTILINE)

/**
 * Reads the metadata block of a .user.js file. Unknown keys are ignored; missing @match means the script
 * runs everywhere, which is how browsers treat a script with only @include.
 */
fun parseUserScriptMeta(code: String): UserScriptMeta {
    val block = META_BLOCK.find(code)?.groupValues?.get(1) ?: return UserScriptMeta()
    val single = HashMap<String, String>()
    val matches = ArrayList<String>()
    META_LINE.findAll(block).forEach { m ->
        val key = m.groupValues[1].lowercase()
        val value = m.groupValues[2].trim()
        if (value.isEmpty()) return@forEach
        when (key) {
            "match", "include" -> matches.add(value)
            "run-at" -> single["run-at"] = value.lowercase()
            "name" -> if (single["name"] == null) single["name"] = value
            "description" -> if (single["description"] == null) single["description"] = value
            "version" -> single["version"] = value
            "namespace" -> single["namespace"] = value
        }
    }
    val name = single["name"]?.takeIf { it.isNotBlank() }
        ?: code.lineSequence().firstOrNull { it.isNotBlank() && !it.trimStart().startsWith("//") }?.take(60)
        ?: "User script"
    return UserScriptMeta(
        name = name,
        description = single["description"].orEmpty(),
        matches = matches,
        runAt = when (single["run-at"]) {
            InstalledScript.RUN_AT_START -> InstalledScript.RUN_AT_START
            InstalledScript.RUN_AT_IDLE -> InstalledScript.RUN_AT_IDLE
            else -> InstalledScript.RUN_AT_END
        },
    )
}

class UserScriptMeta(
    val name: String = "User script",
    val description: String = "",
    val matches: List<String> = emptyList(),
    val runAt: String = InstalledScript.RUN_AT_END,
)
