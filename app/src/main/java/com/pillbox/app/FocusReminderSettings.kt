package com.pillbox.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pillbox.app.reminder.FocusNotifications
import com.pillbox.app.reminder.FocusPermissions
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.reminder.PermissionState

@Composable
internal fun FocusReminderSettings(notifications: FocusNotifications, focus: FocusService, warningOnly: Boolean) {
    val state by notifications.status.collectAsState()
    FocusReminderEntry(
        state = state,
        warningOnly = warningOnly,
        onToggle = {
            notifications.setEnabled(it)
            focus.refreshReminder()
        },
        onPermission = { notifications.requestNotification(focus::refreshReminder) },
        onExact = notifications::requestExact,
        onChannel = { notifications.openSettings() },
        onRetry = focus::refreshReminder,
    )
}

@Composable
internal fun FocusReminderEntry(
    state: FocusPermissions,
    warningOnly: Boolean,
    onToggle: (Boolean) -> Unit,
    onPermission: () -> Unit,
    onExact: () -> Unit,
    onChannel: () -> Unit,
    onRetry: () -> Unit,
) {
    var show by rememberSaveable { mutableStateOf(false) }
    if (!warningOnly || state.warning != null) {
        TextButton(
            onClick = { show = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(state.warning ?: if (state.enabled) "专注结束提醒 · 已开启" else "专注结束提醒 · 已关闭")
        }
    }
    if (!show) return
    AlertDialog(
        onDismissRequest = { show = false },
        title = { Text("专注结束提醒") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(state.enabled, role = Role.Switch, onValueChange = onToggle),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("倒计时到点提醒", modifier = Modifier.weight(1f))
                    Switch(checked = state.enabled, onCheckedChange = null)
                }
                Text("番茄和自定义倒计时结束时提醒。自由计时和提前结束时不提醒。")
                if (state.enabled) {
                    state.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (state.permission != PermissionState.GRANTED) {
                        TextButton(onClick = onPermission, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (state.permission == PermissionState.NOT_REQUESTED) "允许通知" else "打开应用通知设置")
                        }
                    }
                    if (!state.exact) {
                        TextButton(onClick = onExact, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("允许精确闹钟")
                        }
                    }
                    if (state.failed) {
                        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("重新安排提醒")
                        }
                    }
                    TextButton(onClick = onChannel, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("通知、声音和振动")
                    }
                    Text("声音和振动遵循系统静音与勿扰设置。")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { show = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("完成") }
        },
    )
}
