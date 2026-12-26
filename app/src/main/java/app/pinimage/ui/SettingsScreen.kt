package app.pinimage.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.pinimage.BuildConfig
import app.pinimage.R
import app.pinimage.data.AppSettings
import app.pinimage.data.BackupProblem
import app.pinimage.data.BackupState
import app.pinimage.update.Release
import app.pinimage.update.UpdateProblem
import app.pinimage.update.UpdateState
import kotlin.math.roundToInt

class SettingsActions(
    val setInstantPin: (Boolean) -> Unit,
    val setCapture: (Boolean) -> Unit,
    val setAutoSave: (Boolean) -> Unit,
    val setRememberPosition: (Boolean) -> Unit,
    val setRememberSize: (Boolean) -> Unit,
    val setSnapToEdge: (Boolean) -> Unit,
    val setDefaultOpacity: (Float) -> Unit,
    val setNotifications: () -> Unit,
    val setAutoUpdate: (Boolean) -> Unit,
    val checkUpdate: () -> Unit,
    val installUpdate: (Release) -> Unit,
    val retryUpdate: () -> Unit,
    val saveBackup: () -> Unit,
    val restoreBackup: () -> Unit,
)

@Composable
fun SettingsScreen(settings: AppSettings.Snapshot, captureOn: Boolean, notificationsOn: Boolean, update: UpdateState, backup: BackupState, actions: SettingsActions) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ScreenHeader(stringResource(R.string.tab_settings))
            SectionCard(stringResource(R.string.settings_capture)) {
                SwitchRow(R.string.capture_button, captureOn, actions.setCapture)
                SwitchRow(R.string.instant_pin, settings.instantPin, actions.setInstantPin)
                SwitchRow(R.string.auto_save, settings.autoSaveScreenshot, actions.setAutoSave)
            }
            SectionCard(stringResource(R.string.settings_floating)) {
                SwitchRow(R.string.remember_position, settings.rememberPosition, actions.setRememberPosition)
                SwitchRow(R.string.remember_size, settings.rememberSize, actions.setRememberSize)
                SwitchRow(R.string.snap_to_edge, settings.snapToEdge, actions.setSnapToEdge)
                SwitchRow(R.string.notification_controls, notificationsOn) { actions.setNotifications() }
                OpacityRow(settings.defaultOpacity, actions.setDefaultOpacity)
            }
            SectionCard(stringResource(R.string.settings_backup)) { BackupRow(backup, actions) }
            SectionCard(stringResource(R.string.settings_app)) {
                SwitchRow(R.string.auto_update, settings.autoUpdate, actions.setAutoUpdate)
                UpdateRow(update, actions)
            }
        }
    }
}

@Composable
private fun SwitchRow(@StringRes title: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = MaterialTheme.colorScheme.outline,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpacityRow(value: Float, onChange: (Float) -> Unit) {
    var dragged by remember(value) { mutableFloatStateOf(value) }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.default_opacity), style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = dragged,
            onValueChange = { dragged = (it * 100).roundToInt() / 100f },
            onValueChangeFinished = { onChange(dragged) },
            valueRange = 0.2f..1f,
            thumb = { SliderDefaults.Thumb(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, thumbSize = DpSize(18.dp, 18.dp)) },
            track = { state ->
                val share = (state.value - 0.2f) / 0.8f
                Box(Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.outline, CircleShape)) {
                    Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).height(4.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                }
            },
            modifier = Modifier.weight(1f),
        )
        Text(
            stringResource(R.string.percent_value, (dragged * 100).roundToInt()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.widthIn(min = 40.dp),
        )
    }
}

@Composable
private fun UpdateRow(state: UpdateState, actions: SettingsActions) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.version_value, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyLarge)
            val note = when (state) {
                is UpdateState.Checking -> stringResource(R.string.update_checking)
                is UpdateState.Current -> stringResource(R.string.update_current)
                is UpdateState.Installing -> stringResource(R.string.update_installing)
                is UpdateState.Failed -> stringResource(state.problem.message)
                else -> null
            }
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state is UpdateState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state is UpdateState.Downloading) {
                Spacer(Modifier.size(8.dp))
                ProgressLine(state.progress)
            }
        }
        when (state) {
            is UpdateState.Idle, is UpdateState.Current -> SideAction(stringResource(R.string.check_update), actions.checkUpdate)
            is UpdateState.Available -> MainAction(R.drawable.ic_update, stringResource(R.string.update_to, state.release.version), { actions.installUpdate(state.release) })
            is UpdateState.Failed -> SideAction(stringResource(R.string.retry), actions.retryUpdate)
            is UpdateState.Downloading -> Text(stringResource(R.string.percent_value, (state.progress * 100).roundToInt()), style = MaterialTheme.typography.bodySmall)
            is UpdateState.Checking, is UpdateState.Installing -> Unit
        }
    }
}

@Composable
private fun ProgressLine(progress: Float) {
    Box(Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.outline, CircleShape)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
    }
}

@Composable
private fun BackupRow(state: BackupState, actions: SettingsActions) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.backup_content), style = MaterialTheme.typography.bodyLarge)
            val note = when (state) {
                is BackupState.Saved -> pluralStringResource(R.plurals.backup_saved, state.files, state.files)
                is BackupState.Restored -> pluralStringResource(R.plurals.backup_restored, state.files, state.files)
                is BackupState.Failed -> stringResource(state.message)
                else -> null
            }
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state is BackupState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state is BackupState.Working) {
                Spacer(Modifier.size(8.dp))
                ProgressLine(state.progress)
            }
        }
        if (state is BackupState.Working) {
            Text(stringResource(R.string.percent_value, (state.progress * 100).roundToInt()), style = MaterialTheme.typography.bodySmall)
        } else {
            SideAction(stringResource(R.string.backup_save), actions.saveBackup)
            SideAction(stringResource(R.string.backup_restore), actions.restoreBackup)
        }
    }
}

private val BackupState.Failed.message: Int
    @StringRes get() = when (problem) {
        BackupProblem.NotABackup -> R.string.backup_wrong_file
        BackupProblem.Damaged -> R.string.backup_damaged
        BackupProblem.NewerVersion -> R.string.backup_newer
        BackupProblem.NoSpace -> R.string.update_no_space
        BackupProblem.Unreadable -> if (saving) R.string.backup_not_saved else R.string.backup_not_read
    }

internal val UpdateProblem.message: Int
    @StringRes get() = when (this) {
        UpdateProblem.Offline -> R.string.update_offline
        UpdateProblem.Damaged -> R.string.update_damaged
        UpdateProblem.WrongApp -> R.string.update_wrong_app
        UpdateProblem.NoSpace -> R.string.update_no_space
        UpdateProblem.NotInstalled -> R.string.update_not_installed
    }
