package app.upforphotos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.upforphotos.R
import app.upforphotos.data.AppSettings
import app.upforphotos.data.REMIND_DAYS
import app.upforphotos.net.RemotePaths
import app.upforphotos.sync.INTERVAL_HOURS
import app.upforphotos.sync.Schedule
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun SettingsTab(state: UiState, actions: UpActions, padding: PaddingValues) = Page(padding) {
    val settings = state.settings
    var edit by rememberSaveable { mutableStateOf(false) }
    // Signing in worked: the form is no longer needed.
    LaunchedEffect(state.test) { if (state.test == TestState.Ok) edit = false }

    Title(R.string.tab_server)
    if (settings.connected && !edit && state.test !is TestState.Failed) {
        Panel {
            Text(settings.server, style = MaterialTheme.typography.bodyLarge)
            Hint(stringResource(R.string.signed_in_as, settings.username))
            if (state.test == TestState.Ok) Hint(stringResource(if (settings.canAskIndex) R.string.index_yes else R.string.index_no))
            OutlinedButton(onClick = { edit = true }) { Text(stringResource(R.string.edit_server)) }
        }
    } else {
        ServerForm(state, actions)
    }
    if (settings.connected) TargetPanel(settings.targetPath.takeIf { settings.targetChosen }, actions)

    Title(R.string.auto_title)
    Panel {
        Toggle(R.string.auto_title, stringResource(R.string.auto_text), settings.autoUpload) { on ->
            actions.change { it.copy(autoUpload = on) }
        }
        if (settings.autoUpload) SchedulePicker(settings, actions)
        Toggle(R.string.wifi_title, stringResource(R.string.wifi_text), settings.wifiOnly) { on ->
            actions.change { it.copy(wifiOnly = on) }
        }
        Toggle(R.string.charging_title, stringResource(R.string.charging_text), settings.chargingOnly) { on ->
            actions.change { it.copy(chargingOnly = on) }
        }
    }
    Hint(stringResource(R.string.one_way))

    Title(R.string.remind_section)
    RemindPanel(settings, actions)

    Title(R.string.look_title)
    LookPanel(settings.brightness, settings.profile, actions::setLook)
}

@Composable
private fun Title(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.titleMedium)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemindPanel(settings: AppSettings, actions: UpActions) = Panel {
    Toggle(R.string.remind_title, stringResource(R.string.remind_text), settings.remind) { on ->
        actions.change { it.copy(remind = on) }
    }
    if (settings.remind) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            REMIND_DAYS.forEach { days ->
                FilterChip(
                    settings.remindDays == days, onClick = { actions.change { it.copy(remindDays = days) } },
                    label = { Text(stringResource(R.string.days, days)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SchedulePicker(settings: AppSettings, actions: UpActions) = Column(Modifier.selectableGroup()) {
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val time = LocalTime.of(settings.dailyMinute / 60, settings.dailyMinute % 60)
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    Text(stringResource(R.string.schedule_title), style = MaterialTheme.typography.titleSmall)
    for ((schedule, title) in listOf(
        Schedule.ON_NEW_MEDIA to stringResource(R.string.schedule_new),
        Schedule.INTERVAL to stringResource(R.string.schedule_interval),
        Schedule.DAILY to stringResource(R.string.schedule_daily, time),
    )) {
        val selected = settings.schedule == schedule
        Row(
            Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
                actions.change { it.copy(schedule = schedule) }
            }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected, onClick = null)
            Text(title, Modifier.padding(start = 12.dp).weight(1f))
            if (selected && schedule == Schedule.DAILY) {
                TextButton(onClick = { pickTime = true }) { Text(stringResource(R.string.change_time)) }
            }
        }
        if (selected && schedule == Schedule.INTERVAL) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                INTERVAL_HOURS.forEach { hours ->
                    FilterChip(
                        settings.intervalHours == hours, onClick = { actions.change { it.copy(intervalHours = hours) } },
                        label = { Text(stringResource(R.string.hours, hours)) },
                    )
                }
            }
        }
    }
    Hint(
        stringResource(
            when {
                settings.wifiOnly && settings.chargingOnly -> R.string.schedule_wait_both
                settings.wifiOnly -> R.string.schedule_wait_wifi
                settings.chargingOnly -> R.string.schedule_wait_charger
                else -> R.string.schedule_wait_none
            },
        ),
    )
    if (pickTime) {
        val picker = rememberTimePickerState(settings.dailyMinute / 60, settings.dailyMinute % 60)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            text = { TimePicker(picker) },
            confirmButton = {
                TextButton(onClick = {
                    pickTime = false
                    actions.change { it.copy(dailyMinute = picker.hour * 60 + picker.minute) }
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ColumnScope.ServerForm(state: UiState, actions: UpActions) {
    val saved = state.settings
    var server by rememberSaveable(saved.server) { mutableStateOf(saved.server) }
    var username by rememberSaveable(saved.username) { mutableStateOf(saved.username) }
    // Not saveable: a password must not end up in Android's saved screen state.
    var showPassword by remember { mutableStateOf(false) }
    var password by remember(saved.passwordStored) { mutableStateOf("") }

    OutlinedTextField(
        server,
        {
            server = it
            RemotePaths.userIn(it)?.let { name -> username = name }
        },
        Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.server_label)) },
        supportingText = { Text(stringResource(R.string.server_hint)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    if (RemotePaths.parseServer(server)?.isHttps == false) {
        Panel { Text(stringResource(R.string.http_warning)) }
    }
    OutlinedTextField(
        username, { username = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.user_label)) },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
    )
    OutlinedTextField(
        password, { password = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.password_label)) },
        placeholder = if (saved.passwordStored.isEmpty()) null else ({ Text(stringResource(R.string.password_saved)) }),
        supportingText = { Text(stringResource(R.string.password_help)) },
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TextButton(onClick = { showPassword = !showPassword }) {
                Text(stringResource(if (showPassword) R.string.hide else R.string.show))
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    val running = state.test == TestState.Running
    Button(onClick = { actions.testConnection(server, username, password) }, enabled = !running) {
        Text(stringResource(if (running) R.string.testing else R.string.test_button))
    }
    when (val test = state.test) {
        is TestState.Failed -> Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(test.kind.message))
                if (!state.onWifi && test.kind.isNetwork) Text(stringResource(R.string.no_wifi_server))
                if (test.detail.isNotEmpty()) Text(test.detail, style = MaterialTheme.typography.bodySmall)
            }
        }
        else -> Unit
    }
}

@Composable
private fun TargetPanel(target: List<String>?, actions: UpActions) = Panel {
    var confirm by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.target_label), style = MaterialTheme.typography.titleMedium)
    Text(if (target == null) stringResource(R.string.target_missing) else remotePath(target))
    OutlinedButton(onClick = { actions.browse(target?.dropLast(1).orEmpty()) }) {
        Text(stringResource(if (target == null) R.string.choose_folder else R.string.change_folder))
    }
    TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.forget_button)) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.forget_button)) },
            text = { Text(stringResource(R.string.forget_text)) },
            confirmButton = {
                TextButton(onClick = { confirm = false; actions.forgetUploads() }) { Text(stringResource(R.string.forget_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
