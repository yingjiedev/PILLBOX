package com.pillbox.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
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
import com.pillbox.app.reminder.FocusTimerNotification
import androidx.compose.ui.platform.testTag
import com.pillbox.core.designsystem.component.ReminderActionButton
import com.pillbox.core.designsystem.component.ReminderBell
import com.pillbox.core.designsystem.component.ReminderChannelControls
import com.pillbox.core.designsystem.component.ReminderSettingsSheet
import com.pillbox.core.designsystem.component.reminderChannelLabel
import com.pillbox.core.designsystem.theme.PillboxColor

@Composable
internal fun FocusAlertSettings(
    alerts: FocusNotifications,
    onRefresh: () -> Unit,
    onOpenSound: () -> Unit,
    onExact: () -> Unit,
    timer: FocusTimerNotification? = null,
    onOpenTimer: () -> Unit = {},
) {
    val state by alerts.status.collectAsState()
    var show by rememberSaveable { mutableStateOf(false) }
    val channelLabel = reminderChannelLabel(state.sound, state.vibration)
    val label = when {
        !state.enabled -> "已关闭"
        !state.allowed -> "需开启通知"
        state.failed -> "需重试"
        !state.exact -> "可能延迟"
        else -> "已开启，" + channelLabel
    }
    ReminderBell(
        description = "结束提醒",
        status = label,
        active = state.enabled,
        onClick = { show = true },
    )
    if (!show) return
    ReminderSettingsSheet(title = "结束提醒", onDismiss = { show = false }) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = state.enabled,
                role = Role.Switch,
                onValueChange = {
                    alerts.setEnabled(it)
                    onRefresh()
                },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text("倒计时结束提醒", style = MaterialTheme.typography.titleMedium)
                Text(
                    "提前结束和正计时不提醒。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceMuted,
                )
            }
            Switch(checked = state.enabled, onCheckedChange = null)
        }
        if (state.enabled) {
            HorizontalDivider(color = PillboxColor.Divider)
            if (!state.allowed) {
                Text("系统通知已关闭，无法发送结束提醒。", color = PillboxColor.OnSurfaceVariant)
                ReminderActionButton("开启通知", onClick = onOpenSound)
            } else {
                if (state.failed || !state.exact) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (state.failed) "后台提醒未安排" else "后台提醒可能延迟",
                            color = if (state.failed) MaterialTheme.colorScheme.error else PillboxColor.OnSurfaceVariant,
                        )
                        TextButton(
                            onClick = if (state.failed) onRefresh else onExact,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(if (state.failed) "重试" else "允许精确闹钟") }
                    }
                }
                ReminderChannelControls(channelLabel, onOpenSound, alerts::sendTest)
            }
        }
        if (timer != null) {
            val enabled by timer.enabled.collectAsState()
            HorizontalDivider(color = PillboxColor.Divider)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("focus-timer-setting")
                    .toggleable(value = enabled, role = Role.Switch, onValueChange = timer::setEnabled),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("显示计时通知", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "静音显示计时，解锁后可暂停或继续。结束专注需回到应用确认。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceMuted,
                    )
                }
                Switch(checked = enabled, onCheckedChange = null)
            }
            if (enabled && !timer.allowed) {
                Text("计时通知不可用，仍可在应用内计时。", color = PillboxColor.OnSurfaceVariant)
                ReminderActionButton("开启计时通知", onClick = onOpenTimer)
            }
        }
    }
}
