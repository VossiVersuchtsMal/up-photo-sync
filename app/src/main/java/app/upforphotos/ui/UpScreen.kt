package app.upforphotos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.upforphotos.R
import app.upforphotos.data.AppSettings
import app.upforphotos.media.MediaAccess
import app.upforphotos.net.RemotePaths
import app.upforphotos.update.UpdateChecker
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpScreen(state: UiState, actions: UpActions, startTab: Int = 0) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    val saved = Selection(state.settings)
    var draft by remember(saved) { mutableStateOf(saved) }
    // Setup continues with the folders on the phone as soon as the target folder is known.
    val chooseFolders = state.settings.connected && state.settings.targetChosen && !state.settings.foldersChosen
    LaunchedEffect(chooseFolders) { if (chooseFolders) tab = 1 }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    Logo(state.settings.profile, 44.dp, Modifier.padding(horizontal = 12.dp))
                },
                title = {
                    // The logo already says "UP"; screen readers get the whole name.
                    val name = stringResource(R.string.app_name) + " for PhotoPrism"
                    Text("for PhotoPrism", Modifier.semantics { contentDescription = name }, fontWeight = FontWeight.Medium)
                },
            )
        },
        bottomBar = {
            NavigationBar {
                listOf(
                    R.drawable.ic_cloud_up to R.string.tab_status,
                    R.drawable.ic_folder to R.string.tab_folders,
                    R.drawable.ic_settings to R.string.tab_settings,
                    R.drawable.ic_info to R.string.tab_info,
                ).forEachIndexed { index, (icon, label) ->
                    NavigationBarItem(
                        selected = tab == index, onClick = { tab = index },
                        icon = { Icon(painterResource(icon), null) }, label = { Text(stringResource(label)) },
                    )
                }
            }
        },
    ) { padding ->
        when (tab) {
            0 -> StatusTab(state, actions, padding, openFolders = { tab = 1 }, openSettings = { tab = 2 })
            1 -> FoldersTab(state, padding, draft, { draft = it }) { selection, start ->
                draft = selection
                actions.saveSelection(selection, start)
                tab = 0
            }
            3 -> InfoTab(state, actions, padding)
            else -> if (state.browser != null) {
                FolderPicker(state.browser, state.onWifi, actions, padding)
            } else {
                SettingsTab(state, actions, padding)
            }
        }
    }
    (state.test as? TestState.Asking)?.let { asking ->
        CertificateDialog(asking.certificate, { actions.answerCertificate(true) }, { actions.answerCertificate(false) })
    }
}

@Composable
internal fun Page(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
)

@Composable
internal fun Panel(highlight: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.fillMaxWidth(),
    colors = if (highlight) {
        CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    } else {
        CardDefaults.cardColors()
    },
) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }

@Composable
private fun StatusTab(
    state: UiState, actions: UpActions, padding: PaddingValues, openFolders: () -> Unit, openSettings: () -> Unit,
) = Page(padding) {
    val settings = state.settings
    state.update.announced?.let { UpdateBanner(it, actions) }
    if (state.access != MediaAccess.FULL) AccessPanel(state.access, actions)
    if (state.restricted && settings.autoUpload) {
        Panel(highlight = true) {
            Text(stringResource(R.string.restricted_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.restricted_text))
            Button(onClick = actions::openAppSettings) { Text(stringResource(R.string.access_settings)) }
        }
    }
    if (!settings.ready) {
        Logo(settings.profile, 144.dp, Modifier.align(Alignment.CenterHorizontally))
        Panel(highlight = true) {
            Text(
                stringResource(
                    when {
                        !settings.connected -> R.string.setup_server_title
                        !settings.targetChosen -> R.string.setup_folder_title
                        else -> R.string.setup_phone_title
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(
                    when {
                        !settings.connected -> R.string.setup_server_text
                        !settings.targetChosen -> R.string.setup_folder_text
                        else -> R.string.setup_phone_text
                    },
                ),
            )
            Button(onClick = {
                if (settings.connected && settings.targetChosen) {
                    openFolders()
                } else {
                    openSettings()
                    if (settings.connected) actions.browse(emptyList())
                }
            }) {
                Text(stringResource(if (settings.connected) R.string.choose_folder else R.string.setup_server_button))
            }
        }
    } else if (state.access == MediaAccess.FULL) {
        ServerRow(state, actions)
        if (settings.syncOverdue) OverduePanel(settings)
        UploadPanel(state, actions, openFolders, openSettings)
    }

    val overview = state.overview
    if (settings.ready && overview != null && overview.synced.isNotEmpty()) {
        Text(stringResource(R.string.synced_title), style = MaterialTheme.typography.titleMedium)
        SyncedFolders(overview.synced, activePath = state.progress?.folder)
        if (overview.failed > 0) OutlinedButton(onClick = actions::uploadNow) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
private fun UpdateBanner(version: String, actions: UpActions) = Panel(highlight = true) {
    val links = LocalUriHandler.current
    Text(stringResource(R.string.update_available, version), style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { runCatching { links.openUri(UpdateChecker.DOWNLOAD_PAGE) } }) { Text(stringResource(R.string.update_open)) }
        TextButton(onClick = { actions.dismissUpdate(version) }) { Text(stringResource(R.string.update_dismiss)) }
    }
}

internal fun dateTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(millis))

@Composable
private fun AccessPanel(access: MediaAccess, actions: UpActions) = Panel(highlight = true) {
    var asked by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.access_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(
            when (access) {
                MediaAccess.SELECTED_ONLY -> R.string.access_selected
                MediaAccess.NO_LOCATION -> R.string.access_location
                else -> R.string.access_none
            },
        ),
    )
    Button(onClick = { asked = true; actions.requestAccess() }) { Text(stringResource(R.string.access_button)) }
    // Android stops showing the question after two refusals.
    if (asked) TextButton(onClick = actions::openAppSettings) { Text(stringResource(R.string.access_settings)) }
}

/** Changes on the folder page; they take effect when the user confirms them. */
data class Selection(val all: Boolean, val folders: Set<String>, val videos: Boolean, val existing: Boolean) {
    constructor(s: AppSettings) : this(s.allFolders, s.folders, s.includeVideos, s.includeExisting)

    fun applyTo(s: AppSettings) =
        s.copy(foldersChosen = true, allFolders = all, folders = folders, includeVideos = videos, includeExisting = existing)

    fun files(found: List<FolderInfo>) =
        found.filter { all || it.path in folders }.sumOf { if (videos) it.count else it.count - it.videos }
}

@Composable
private fun FoldersTab(
    state: UiState, padding: PaddingValues, draft: Selection, onDraft: (Selection) -> Unit, onSave: (Selection, start: Boolean) -> Unit,
) {
    val settings = state.settings
    var ask by rememberSaveable { mutableStateOf(false) }
    // Chosen folders stay visible while they contain no photos.
    val found = state.overview?.folders.orEmpty()
    val folders = found + (settings.folders - found.map { it.path }.toSet()).map { FolderInfo(it, 0) }
    val saved = Selection(settings)
    val added = if (draft.all) emptySet() else if (settings.foldersChosen) draft.folders - saved.folders else draft.folders
    val unconfirmed = !settings.foldersChosen && (draft.all || draft.folders.isNotEmpty())
    val since = remember(settings.sinceSec) {
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(settings.sinceSec * 1000))
    }
    Column(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
            item {
                Text(
                    stringResource(R.string.folders_header), Modifier.padding(bottom = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Panel {
                    Toggle(R.string.all_folders_title, stringResource(R.string.all_folders_text), draft.all) {
                        onDraft(draft.copy(all = it))
                    }
                }
                if (folders.isEmpty()) Text(stringResource(R.string.folders_empty), Modifier.padding(top = 8.dp))
            }
            items(folders, key = { it.path }) { folder ->
                val checked = draft.all || folder.path in draft.folders
                Row(
                    Modifier.fillMaxWidth().toggleable(checked, enabled = !draft.all, role = Role.Checkbox) { on ->
                        onDraft(draft.copy(folders = if (on) draft.folders + folder.path else draft.folders - folder.path))
                    }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked, onCheckedChange = null, enabled = !draft.all, modifier = Modifier.padding(8.dp))
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(folder.path.trimEnd('/').ifEmpty { stringResource(R.string.folder_root) })
                        Hint(stringResource(R.string.items, folder.count))
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Panel {
                    Toggle(R.string.existing_title, stringResource(R.string.existing_text, since), draft.existing) {
                        onDraft(draft.copy(existing = it))
                    }
                    Toggle(R.string.videos_title, null, draft.videos) { onDraft(draft.copy(videos = it)) }
                }
            }
        }
        Button(
            onClick = {
                if (added.isNotEmpty() || draft.all && (!saved.all || !settings.foldersChosen)) ask = true
                // Without new folders there is only something to upload if more kinds of files are included.
                else onSave(draft, draft.existing && !saved.existing || draft.videos && !saved.videos)
            },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            enabled = draft != saved || unconfirmed,
        ) {
            Text(
                stringResource(
                    when {
                        draft != saved || unconfirmed -> R.string.selection_save
                        settings.foldersChosen -> R.string.selection_saved
                        else -> R.string.selection_none
                    },
                ),
            )
        }
    }
    if (ask) {
        AlertDialog(
            onDismissRequest = { ask = false },
            title = { Text(stringResource(R.string.sync_ask)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (draft.all) Text(stringResource(R.string.all_folders_title))
                    added.sorted().forEach { Text("•  " + it.trimEnd('/').ifEmpty { stringResource(R.string.folder_root) }) }
                    Text(
                        if (draft.existing) stringResource(R.string.sync_ask_all, draft.files(found))
                        else stringResource(R.string.existing_ask_text, draft.files(found), since),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { ask = false; onSave(draft.copy(existing = true), true) }) {
                    Text(stringResource(if (draft.existing) R.string.sync_confirm else R.string.existing_all))
                }
                if (!draft.existing) {
                    TextButton(onClick = { ask = false; onSave(draft, true) }) { Text(stringResource(R.string.existing_new)) }
                }
            },
            dismissButton = { TextButton(onClick = { ask = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

internal fun remotePath(path: List<String>) = (listOf("originals") + path).joinToString(" › ")

@Composable
private fun FolderPicker(browser: Browser, onWifi: Boolean, actions: UpActions, padding: PaddingValues) {
    var newFolder by rememberSaveable(browser.path) { mutableStateOf("") }
    val target = browser.path + RemotePaths.folder(newFolder)
    fun back() = if (browser.path.isEmpty()) actions.closeBrowser() else actions.browse(browser.path.dropLast(1))
    BackHandler { back() }
    Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.setup_folder_title), style = MaterialTheme.typography.headlineSmall)
        Hint(stringResource(R.string.setup_folder_text))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(remotePath(browser.path), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = ::back) {
                Text(stringResource(if (browser.path.isEmpty()) R.string.cancel else R.string.folder_up))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (browser.folders == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp)) }
            if (browser.error != null) {
                item {
                    Text(stringResource(browser.error.message), color = MaterialTheme.colorScheme.error)
                    if (!onWifi && browser.error.isNetwork) Hint(stringResource(R.string.no_wifi_server))
                    TextButton(onClick = { actions.browse(browser.path) }) { Text(stringResource(R.string.retry)) }
                }
            } else if (browser.folders?.isEmpty() == true) {
                item { Hint(stringResource(R.string.no_subfolders)) }
            }
            items(browser.folders.orEmpty(), key = { it }) { name ->
                Row(
                    Modifier.fillMaxWidth().clickable { actions.browse(browser.path + name) }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_folder), null, tint = MaterialTheme.colorScheme.primary)
                    Text(name, Modifier.padding(start = 16.dp))
                }
            }
        }
        OutlinedTextField(
            newFolder, { newFolder = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.new_folder)) },
        )
        Hint(stringResource(R.string.target_result, remotePath(target)))
        Button(
            onClick = { actions.useFolder(browser.path, newFolder) },
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            enabled = browser.folders != null && browser.error == null,
        ) { Text(stringResource(if (newFolder.isBlank()) R.string.use_folder else R.string.create_folder)) }
    }
}

@Composable
internal fun Toggle(title: Int, text: String?, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
        if (text != null) Hint(text)
    }
    Spacer(Modifier.width(16.dp))
    Switch(checked, onCheckedChange = null)
}

@Composable
internal fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
