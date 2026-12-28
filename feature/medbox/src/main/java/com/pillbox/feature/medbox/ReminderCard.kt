package com.pillbox.feature.medbox

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderControl
import com.pillbox.core.model.reminder.ReminderScheduleStatus
import com.pillbox.core.model.reminder.ReminderSettings
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 全应用共享一次系统能力读取，避免授权回调与页面摘要各自保留旧状态。 */
class ReminderUiState internal constructor(
    internal val control: ReminderControl,
    schedule: State<ReminderScheduleStatus>,
) {
    internal val scheduleStatus by schedule
    internal var permission by mutableStateOf(control.permissionState())
        private set
    internal var channelEnabled by mutableStateOf(control.notificationChannelEnabled())
        private set
    internal var exactAllowed by mutableStateOf(control.exactAlarmAllowed())
        private set

    val warning: String?
        get() = when {
            permission != PermissionState.GRANTED -> "通知未开启，查看设置"
            !channelEnabled -> "提醒渠道已关闭，查看设置"
            scheduleStatus == ReminderScheduleStatus.FAILED -> "提醒未安排，查看设置"
            !exactAllowed || scheduleStatus == ReminderScheduleStatus.MAY_BE_DELAYED -> "提醒可能延迟，查看设置"
            else -> null
        }

    internal fun readAvailability() {
        permission = control.permissionState()
        channelEnabled = control.notificationChannelEnabled()
        exactAllowed = control.exactAlarmAllowed()
    }
}

@Composable
fun rememberReminderUiState(control: ReminderControl): ReminderUiState {
    val schedule = control.scheduleStatus.collectAsState()
    val state = remember(control) { ReminderUiState(control, schedule) }
    LaunchedEffect(state, state.scheduleStatus) { state.readAvailability() }
    // 从系统设置返回后，权限或渠道变化时补排提醒，避免每次切换页面都重排。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val permission = state.permission
        val channel = state.channelEnabled
        val exact = state.exactAllowed
        state.readAvailability()
        if (permission != state.permission || channel != state.channelEnabled || exact != state.exactAllowed) {
            control.refresh()
        }
    }
    return state
}

/**
 * 服药提醒设置。
 *
 * 提醒时间归药盒模块所有，这里只发起启停与改时间；
 * 权限与精确闹钟由平台层给出结论，界面只做提示与入口。
 */
@Composable
internal fun ReminderCard(
    state: ReminderUiState,
    settings: ReminderSettings,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val control = state.control
    var message by rememberSaveable { mutableStateOf<String?>(null) }

    fun requestNotificationPermission() {
        control.requestPermission { result ->
            if (result == PermissionState.GRANTED) control.refresh()
            state.readAvailability()
        }
    }

    /**
     * 选时间：未设置过时从默认时间开始。
     *
     * @param enableAfter 选完时间后直接开启提醒；从开关失败路径进来时为 true，
     * 这样用户不必先选时间再点一次开关。
     */
    fun openTimePicker(enableAfter: Boolean = false) {
        val current = settings.time ?: DEFAULT_REMINDER_TIME
        TimePickerDialog(
            context,
            { _, hour, minute ->
                val targetEnabled = enableAfter || settings.enabled
                val result = control.update(targetEnabled, LocalTime.of(hour, minute))
                if (result is WriteResult.Ok) {
                    message = null
                    state.readAvailability()
                    if (targetEnabled && state.permission == PermissionState.NOT_REQUESTED) {
                        requestNotificationPermission()
                    }
                } else {
                    message = "提醒时间保存失败，请重试。"
                }
            },
            current.hour,
            current.minute,
            true,
        ).show()
    }

    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "服药提醒",
                style = MaterialTheme.typography.titleMedium,
                color = PillboxColor.OnSurface,
            )
            Text(
                text = "点击通知可打开当天的打卡页。",
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )

            val enabled = settings.enabled
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = enabled,
                        role = Role.Switch,
                        onValueChange = { checked ->
                            val result = control.update(checked, null)
                            if (result is WriteResult.Ok) {
                                message = null
                                state.readAvailability()
                                // 首次开启时申请通知权限，避免提醒排了却发不出来。
                                if (checked && state.permission == PermissionState.NOT_REQUESTED) {
                                    requestNotificationPermission()
                                }
                            } else if (result == WriteResult.Error(WriteResult.Reason.INVALID_REMINDER_TIME)) {
                                message = "先选一个提醒时间，再开启每日提醒。"
                                openTimePicker(enableAfter = true)
                            } else {
                                message = "提醒开关保存失败，请重试。"
                            }
                        },
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "每日提醒",
                        style = MaterialTheme.typography.bodyLarge,
                        color = PillboxColor.OnSurface,
                    )
                    Text(
                        text = "关闭时保留上次设置的时间",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
                Switch(checked = enabled, onCheckedChange = null)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "提醒时间",
                        style = MaterialTheme.typography.bodyLarge,
                        color = PillboxColor.OnSurface,
                    )
                    Text(
                        text = settings.time?.format(TIME_FORMAT) ?: "尚未设置",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
                TextButton(onClick = { openTimePicker() }) {
                    Text(if (settings.time == null) "设置时间" else "修改")
                }
            }

            if (state.scheduleStatus == ReminderScheduleStatus.FAILED) {
                Text(
                    text = "系统安排提醒未完成。",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(
                    onClick = {
                        control.refresh()
                        state.readAvailability()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("重试提醒")
                }
            }

            if (state.permission != PermissionState.GRANTED) {
                Text(
                    text = "应用通知未开启，服药提醒无法送达。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                // 还没问过才弹系统对话框；已被拒绝或系统根本不支持运行时授权时，
                // 只能由用户去系统设置打开。
                if (state.permission == PermissionState.NOT_REQUESTED) {
                    TextButton(onClick = { requestNotificationPermission() }) {
                        Text("开启通知权限")
                    }
                } else {
                    TextButton(onClick = { openNotificationSettings(context) }) {
                        Text("去系统设置")
                    }
                }
            } else if (!state.channelEnabled) {
                Text(
                    text = "系统已关闭「每日提醒」通知渠道，服药提醒无法送达。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                TextButton(onClick = control::openNotificationChannelSettings) {
                    Text("打开每日提醒渠道设置")
                }
            }

            if (state.permission == PermissionState.GRANTED && state.channelEnabled &&
                (!state.exactAllowed || state.scheduleStatus == ReminderScheduleStatus.MAY_BE_DELAYED)
            ) {
                Text(
                    text = "系统暂时无法安排精确提醒，实际送达时间可能延迟。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                TextButton(onClick = control::requestExactAlarmPermission) {
                    Text("去系统设置允许精确提醒")
                }
            }

            message?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** 打开系统的应用通知设置页；部分 ROM 没有该页面时静默失败。 */
private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private val DEFAULT_REMINDER_TIME: LocalTime = LocalTime.of(21, 0)

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
