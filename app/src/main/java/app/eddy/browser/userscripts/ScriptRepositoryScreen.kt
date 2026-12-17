package app.eddy.browser.userscripts

import app.eddy.browser.R
import app.eddy.browser.browser.BrowserViewModel
import app.eddy.browser.browser.Screen
import app.eddy.browser.settings.SettingsFootnote
import app.eddy.browser.settings.SwitchRow
import app.eddy.browser.ui.components.EmptyState
import app.eddy.browser.ui.components.ScreenScaffold
import app.eddy.browser.ui.components.SearchField
import app.eddy.browser.ui.theme.Dimens
import app.eddy.browser.util.str
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The script catalog, ported from BetterVia's repository dialog: a remote list grouped by category plus the
 * scripts already installed. Installing downloads the .user.js body and keeps it on disk, so a script keeps
 * working when the catalog or its mirrors change.
 */
@Composable
fun ScriptRepositoryScreen(vm: BrowserViewModel) {
    val tag = remember { catalogLanguageTag() }
    val installed by vm.userScripts.scripts.collectAsStateWithLifecycle(emptyList())
    val installedIds = remember(installed) { installed.map { it.id }.toSet() }
    val catalog = vm.scriptCatalog

    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<RepoScript?>(null) }
    var confirmRemove by remember { mutableStateOf<InstalledScript?>(null) }
    var showFormat by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val pickScript = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val name = queryName(context, uri)
            val code = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            vm.installUserScriptFromFile(name, code)
        }.onFailure { vm.installUserScriptFromFile("", null) }
    }

    // Fetch once per process, and again the first time the screen opens with nothing cached.
    LaunchedEffect(Unit) { vm.ensureScriptCatalogLoaded() }

    ScreenScaffold(
        str(R.string.user_scripts),
        onBack = { vm.screen = Screen.SETTINGS },
        actions = {
            TextButton({ showFormat = true }) { Text(str(R.string.script_format_title)) }
            TextButton({ pickScript.launch("*/*") }) { Icon(Icons.Rounded.Upload, null, Modifier.size(18.dp)); Text(str(R.string.upload_script)) }
            if (catalog.loading) {
                CircularProgressIndicator(Modifier.size(20.dp).padding(end = 4.dp), strokeWidth = 2.dp)
            } else {
                TextButton({ vm.refreshScriptCatalog() }) { Text(str(R.string.refresh)) }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Dimens.gutter, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TabChip(str(R.string.catalog), tab == 0) { tab = 0 }
                TabChip(str(R.string.installed), tab == 1) { tab = 1 }
            }
            SearchField(query, { query = it }, str(R.string.search_scripts), Modifier.padding(top = 4.dp))
            if (tab == 0) {
                CatalogTab(vm, catalog, tag, query, installedIds, category, { category = it }) { detail = it }
            } else {
                InstalledTab(vm, installed, query) { confirmRemove = it }
            }
        }
    }

    detail?.let { script ->
        ScriptDetailDialog(
            script = script,
            tag = tag,
            installed = script.id in installedIds,
            busy = vm.installingScript == script.id,
            onInstall = { vm.installScript(script) { ok -> if (ok) detail = null } },
            onDismiss = { detail = null },
        )
    }

    confirmRemove?.let { script ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text(str(R.string.remove_user_script)) },
            text = { Text(str(R.string.this_deletes_the_script_from_eddy, script.name)) },
            confirmButton = {
                TextButton({
                    confirmRemove = null
                    vm.removeUserScript(script)
                }) { Text(str(R.string.delete_4)) }
            },
            dismissButton = { TextButton({ confirmRemove = null }) { Text(str(R.string.cancel)) } },
        )
    }

    if (showFormat) {
        AlertDialog(
            onDismissRequest = { showFormat = false },
            title = { Text(str(R.string.script_format_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(str(R.string.script_format_help), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton({ showFormat = false }) { Text(str(R.string.done)) } },
        )
    }
}

/** Best-effort display name for a picked content Uri. */
private fun queryName(context: android.content.Context, uri: Uri): String {
    val projection = arrayOf(android.provider.OpenableColumns.DISPLAY_NAME)
    return runCatching {
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: "user-script.js"
}

@Composable
private fun CatalogTab(
    vm: BrowserViewModel,
    catalog: CatalogState,
    tag: String,
    query: String,
    installedIds: Set<String>,
    category: String?,
    onCategory: (String?) -> Unit,
    onOpen: (RepoScript) -> Unit,
) {
    val categories = catalog.categories
    val scripts = remember(catalog.scripts, query, category) {
        val q = query.trim().lowercase()
        catalog.scripts.filter { script ->
            (category == null || script.category == category) &&
                (q.isEmpty() || script.name(tag).lowercase().contains(q) || script.description(tag).lowercase().contains(q))
        }
    }

    if (catalog.loading && catalog.scripts.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    catalog.error?.let { message ->
        Box(Modifier.fillMaxSize().padding(Dimens.gutterLarge), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(str(R.string.catalog_unavailable), style = MaterialTheme.typography.titleMedium)
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton({ vm.refreshScriptCatalog() }) { Text(str(R.string.try_again)) }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        if (catalog.fromCache) SettingsFootnote(str(R.string.showing_the_saved_copy))
        if (categories.size > 1) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Dimens.gutter),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CategoryChip(str(R.string.all), category == null) { onCategory(null) }
                categories.take(4).forEach { name -> CategoryChip(name, category == name) { onCategory(name) } }
            }
        }
        if (scripts.isEmpty()) {
            EmptyState(Icons.Rounded.SearchOff, str(R.string.no_scripts_match), str(R.string.try_a_different_search))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
            items(scripts, key = { it.id }) { script ->
                ScriptRow(
                    script = script,
                    tag = tag,
                    installed = script.id in installedIds,
                    busy = vm.installingScript == script.id,
                    onClick = { onOpen(script) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

@Composable
private fun ScriptRow(
    script: RepoScript,
    tag: String,
    installed: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Dimens.gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Icon(Icons.Rounded.Extension, null, Modifier.padding(9.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(script.name(tag), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                script.description(tag),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            busy -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            installed -> Icon(Icons.Rounded.Download, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            else -> Unit
        }
    }
}

@Composable
private fun InstalledTab(
    vm: BrowserViewModel,
    installed: List<InstalledScript>,
    query: String,
    onRemove: (InstalledScript) -> Unit,
) {
    val shown = remember(installed, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) installed else installed.filter { it.name.lowercase().contains(q) || it.description.lowercase().contains(q) }
    }
    if (installed.isEmpty()) {
        EmptyState(Icons.Rounded.Extension, str(R.string.no_scripts_installed), str(R.string.install_one_from_the_catalog))
        return
    }
    if (shown.isEmpty()) {
        EmptyState(Icons.Rounded.SearchOff, str(R.string.no_scripts_match), str(R.string.try_a_different_search))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
        items(shown, key = { it.id }) { script ->
            Column {
                SwitchRow(
                    title = script.name,
                    checked = script.enabled,
                    onChange = { vm.setUserScriptEnabled(script, it) },
                    subtitle = script.description.takeIf { it.isNotBlank() } ?: installedLabel(script),
                    icon = Icons.Rounded.Extension,
                )
                Row(Modifier.fillMaxWidth().padding(start = Dimens.gutterLarge + 40.dp, end = Dimens.gutter, bottom = 8.dp)) {
                    Text(
                        if (script.matches.isEmpty()) str(R.string.every_page) else script.matches.joinToString(", "),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton({ onRemove(script) }) {
                        Icon(Icons.Rounded.Delete, null, Modifier.size(16.dp))
                        Text(str(R.string.delete_4), Modifier.padding(start = 4.dp))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        }
        item { SettingsFootnote(str(R.string.user_scripts_run_only_on_pages_they_match)) }
    }
}

@Composable
private fun ScriptDetailDialog(
    script: RepoScript,
    tag: String,
    installed: Boolean,
    busy: Boolean,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(script.name(tag)) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    script.detail(tag).ifBlank { script.description(tag) },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (script.category.isNotBlank()) {
                    Text(
                        script.category,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = onInstall, enabled = !installed) {
                    Text(str(if (installed) R.string.installed_marker else R.string.install))
                }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(str(R.string.cancel)) } },
    )
}

/** Shown in place of the description when a script's metadata has none: when it was installed. */
private fun installedLabel(script: InstalledScript): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .format(Instant.ofEpochMilli(script.installedAt).atZone(ZoneId.systemDefault()))

