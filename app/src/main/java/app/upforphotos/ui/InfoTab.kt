package app.upforphotos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.upforphotos.R
import app.upforphotos.update.RELEASES
import app.upforphotos.update.UpdateChecker

@Composable
internal fun InfoTab(state: UiState, actions: UpActions, padding: PaddingValues) = Page(padding) {
    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
    val links = LocalUriHandler.current
    val update = state.update
    val available = update.available

    Text(stringResource(R.string.help_title), style = MaterialTheme.typography.titleMedium)
    Panel {
        listOf(
            R.string.help_delay_q to R.string.help_delay_a,
            R.string.help_safe_q to R.string.help_safe_a,
            R.string.help_edit_q to R.string.help_edit_a,
            R.string.help_away_q to R.string.help_away_a,
            R.string.help_sleep_q to R.string.help_sleep_a,
        ).forEach { (question, answer) -> Question(question, answer) }
        OutlinedButton(onClick = actions::openBatterySettings) { Text(stringResource(R.string.battery_button)) }
    }

    Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleMedium)
    Panel {
        Toggle(R.string.update_check, stringResource(R.string.update_check_info), update.enabled, actions::setUpdateCheck)
        val status = when {
            !update.enabled -> null
            available != null -> stringResource(R.string.update_available, available)
            update.checking -> stringResource(R.string.update_checking)
            update.failed -> stringResource(R.string.update_failed)
            update.checkedMillis > 0 -> stringResource(R.string.update_none)
            else -> stringResource(R.string.update_check_now)
        }
        Entry(stringResource(R.string.version, update.installed), status, enabled = update.enabled) {
            if (available == null) actions.checkForUpdate()
            else runCatching { links.openUri(UpdateChecker.DOWNLOAD_PAGE) }
        }
        Entry(stringResource(R.string.whats_new), stringResource(R.string.whats_new_info)) { showWhatsNew = true }
        Entry(stringResource(R.string.view_on_github), stringResource(R.string.view_on_github_info)) {
            runCatching { links.openUri(UpdateChecker.PROJECT_PAGE) }
        }
    }
    Text(stringResource(R.string.about_text))
    Hint(stringResource(R.string.unofficial))
    Hint(stringResource(R.string.trademark))
    if (showWhatsNew) WhatsNewDialog { showWhatsNew = false }
}

@Composable
private fun Question(question: Int, answer: Int) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 8.dp)) {
        Text((if (open) "–  " else "+  ") + stringResource(question), style = MaterialTheme.typography.bodyLarge)
        if (open) Hint(stringResource(answer))
    }
}

@Composable
private fun Entry(title: String, text: String?, enabled: Boolean = true, onClick: () -> Unit) =
    Column(Modifier.fillMaxWidth().clickable(enabled, onClick = onClick).padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (text != null) Hint(text)
    }

/** All versions with their changes, newest first. */
@Composable
fun WhatsNewDialog(onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.whats_new)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RELEASES.forEach { release ->
                Text(
                    stringResource(R.string.version, release.version),
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                )
                stringArrayResource(release.changes).forEach { Text("•  $it") }
            }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
)
