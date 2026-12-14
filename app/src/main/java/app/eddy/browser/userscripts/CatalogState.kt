package app.eddy.browser.userscripts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * What the script catalog screen shows: the last loaded list, whether a fetch is running, and why the last one
 * failed. Compose state rather than a flow because only the repository screen reads it.
 */
class CatalogState {
    var scripts by mutableStateOf<List<RepoScript>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** True when [scripts] came from the on-disk copy because the network failed. */
    var fromCache by mutableStateOf(false)
        private set

    /** JSON order, except the catch-all category, which sorts last. */
    val categories: List<String>
        get() = scripts.map { it.category }.distinct()
            .sortedWith(compareBy({ if (it == ScriptRepository.Catalog.OTHER_CATEGORY) 1 else 0 }, { it }))

    fun startLoading() {
        loading = true
        error = null
    }

    fun success(list: List<RepoScript>, cached: Boolean) {
        if (list.isNotEmpty()) scripts = list
        fromCache = cached
        loading = false
        error = null
    }

    fun failure(message: String) {
        loading = false
        error = message
    }
}
