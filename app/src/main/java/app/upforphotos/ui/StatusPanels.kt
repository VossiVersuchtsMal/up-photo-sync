package app.upforphotos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.upforphotos.R
import app.upforphotos.data.AppSettings
import app.upforphotos.net.ErrorKind
import app.upforphotos.net.ServerState
import app.upforphotos.sync.FolderSync
import java.text.DateFormat
import java.util.Date

/** "today, 09:34", "yesterday, 09:34" or "8 days ago". */
@Composable
private fun lastSync(settings: AppSettings): String {
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(settings.lastSyncMillis))
    return when (val days = settings.daysSinceSync()) {
        null -> stringResource(R.string.sync_never)
        0 -> stringResource(R.string.sync_today, time)
        1 -> stringResource(R.string.sync_yesterday, time)
        else -> stringResource(R.string.sync_days_ago, days)
    }
}

@Composable
internal fun OverduePanel(settings: AppSettings) = Card(
    Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.overdue_title, settings.daysSinceSync() ?: 0),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(if (settings.autoUpload) R.string.overdue_auto else R.string.overdue_manual))
    }
}

/** Shows at a glance whether the phone can see the server. */
@Composable
internal fun ServerRow(state: UiState, actions: UpActions) {
    val server = state.server ?: return
    val bad = server == ServerState.UNREACHABLE || server == ServerState.CERTIFICATE
    val color = when {
        bad -> MaterialTheme.colorScheme.error
        server == ServerState.REACHABLE -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                stringResource(
                    when (server) {
                        ServerState.CHECKING -> R.string.server_checking
                        ServerState.REACHABLE -> R.string.server_reachable
                        ServerState.UNREACHABLE -> R.string.server_unreachable
                        ServerState.CERTIFICATE -> R.string.server_certificate
                    },
                ),
                style = MaterialTheme.typography.titleSmall, color = if (bad) color else Color.Unspecified,
            )
            if (server == ServerState.UNREACHABLE) {
                Hint(stringResource(if (state.onWifi) R.string.server_unreachable_hint else R.string.no_wifi_server))
            }
        }
        if (bad) TextButton(onClick = actions::checkServer) { Text(stringResource(R.string.server_check_again)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UploadPanel(
    state: UiState, actions: UpActions, openFolders: () -> Unit, openSettings: () -> Unit,
) = Panel(highlight = true) {
    val settings = state.settings
    val progress = state.progress
    val overview = state.overview
    val pending = overview?.pending ?: 0
    val waiting = progress == null && (state.waiting == Waiting.ASKED || state.waiting == Waiting.AUTOMATIC && pending > 0)
    val noFolder = !settings.allFolders && settings.folders.isEmpty()
    Text(
        when {
            progress != null -> stringResource(R.string.state_uploading, progress.position, progress.total)
            settings.paused -> stringResource(R.string.state_paused)
            waiting && overview?.networkOk == true && !settings.chargingOnly -> stringResource(R.string.state_retry)
            waiting && settings.wifiOnly && !settings.chargingOnly -> stringResource(R.string.state_waiting_wifi)
            waiting -> stringResource(R.string.state_waiting)
            overview == null -> ""
            pending > 0 -> stringResource(R.string.state_pending, pending)
            noFolder -> stringResource(R.string.state_no_folder)
            overview.failed > 0 -> stringResource(R.string.state_failed)
            overview.older > 0 -> stringResource(R.string.state_no_new)
            else -> stringResource(R.string.state_done)
        },
        style = MaterialTheme.typography.headlineSmall,
    )
    // The same numbers as in the list of folders below.
    if (overview != null && overview.synced.isNotEmpty()) {
        Text(stringResource(R.string.folder_progress, overview.synced.sumOf { it.done }, overview.synced.sumOf { it.total }))
    }
    if (progress != null) {
        Text(progress.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        LinearProgressIndicator(
            progress = { if (progress.sizeBytes > 0) progress.sentBytes.toFloat() / progress.sizeBytes else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        if (waiting && settings.wifiOnly && !state.onWifi) Text(stringResource(R.string.no_wifi_upload))
        if (settings.lastError != null) {
            if (!settings.paused) Text(stringResource(R.string.last_problem), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(settings.lastError.message))
            if (!settings.paused && settings.autoActive) Text(stringResource(R.string.auto_retry))
        }
        Text(stringResource(R.string.last_sync, lastSync(settings)))
        if (settings.lastStopped) Text(stringResource(R.string.last_stopped))
        val next = settings.nextStart()
        if (!settings.autoUpload) {
            Text(stringResource(R.string.auto_off))
        } else if (settings.autoActive && !waiting) {
            Text(
                if (next == null) stringResource(R.string.auto_on)
                else stringResource(R.string.next_start, dateTime(next.toInstant().toEpochMilli())),
            )
        }
    }
    val older = overview?.older ?: 0
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (progress != null || waiting) {
            OutlinedButton(onClick = actions::stop) { Text(stringResource(R.string.stop)) }
        } else if (noFolder) {
            Button(onClick = openFolders) { Text(stringResource(R.string.choose_folder)) }
        } else if (settings.lastError == ErrorKind.CERTIFICATE) {
            // The settings show the result; a new certificate can be confirmed there.
            Button(onClick = {
                openSettings()
                actions.testConnection(settings.server, settings.username, "")
            }) { Text(stringResource(R.string.certificate_check)) }
        } else {
            Button(onClick = actions::uploadNow) {
                Text(stringResource(if (pending > 0) R.string.upload_now else R.string.sync_now))
            }
        }
        if (progress == null && !settings.autoUpload) {
            TextButton(onClick = openSettings) { Text(stringResource(R.string.auto_setup)) }
        }
        if (progress == null && !waiting && pending == 0 && older > 0) {
            OutlinedButton(onClick = { actions.change { it.copy(includeExisting = true) } }) { Text(stringResource(R.string.older_button, older)) }
        }
    }
}

/** One line per folder; folders with problems come first and are open. */
@Composable
internal fun SyncedFolders(folders: List<FolderSync>, activePath: String?) = Card(Modifier.fillMaxWidth()) {
    val names = folders.groupingBy { it.path.shortName() }.eachCount()
    folders.sortedByDescending { it.failed > 0 }.forEachIndexed { index, folder ->
        if (index > 0) HorizontalDivider()
        val name = folder.path.shortName()
        // Two folders called "Camera" can only be told apart by the whole path.
        val title = if (names[name] == 1) name else folder.path.trimEnd('/')
        key(folder.path) { FolderRow(folder, title.ifEmpty { stringResource(R.string.folder_root) }, activePath == folder.path) }
    }
}

private fun String.shortName() = trimEnd('/').substringAfterLast('/')

@Composable
private fun FolderRow(folder: FolderSync, title: String, active: Boolean) {
    val problem = folder.failed > 0
    var open by rememberSaveable(problem) { mutableStateOf(problem) }
    val done = folder.total > 0 && folder.done == folder.total
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.details)) { open = !open }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f), maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    active || folder.open > 0 -> stringResource(R.string.folder_count, folder.done, folder.total)
                    problem -> stringResource(R.string.folder_problems, folder.failed)
                    done -> "✓ " + stringResource(R.string.folder_done)
                    folder.older > 0 -> stringResource(R.string.state_no_new)
                    else -> stringResource(R.string.folder_empty)
                },
                color = if (problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(
                painterResource(R.drawable.ic_expand), null, Modifier.size(20.dp).rotate(if (open) 180f else 0f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (folder.total > 0 && !done) {
            LinearProgressIndicator(progress = { folder.done.toFloat() / folder.total }, modifier = Modifier.fillMaxWidth())
        }
        if (open) {
            if (active) Hint(stringResource(R.string.folder_active))
            if (problem) Hint(stringResource(R.string.failed_files, folder.failed))
            if (folder.error != null) Hint(stringResource(folder.error.message))
            Hint(folder.path.trimEnd('/'))
            Hint(stringResource(R.string.folder_progress, folder.done, folder.total))
            if (folder.older > 0) Hint(stringResource(R.string.older_text, folder.older))
            Hint(
                if (folder.lastMillis > 0) stringResource(R.string.folder_last, dateTime(folder.lastMillis))
                else stringResource(R.string.folder_never),
            )
        }
    }
}
