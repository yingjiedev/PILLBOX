package com.pillbox.feature.medbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.component.ReminderChannelControls
import com.pillbox.core.designsystem.component.reminderChannelLabel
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
    internal var channel by mutableStateOf(control.notificationChannel())
        private set
    internal val channelEnabled get() = channel != null
    internal var exactPermissionGranted by mutableStateOf(control.exactAlarmPermissionGranted())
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

    internal val canRetry: Boolean
        get() = permission == PermissionState.GRANTED && channelEnabled &&
            scheduleStatus == ReminderScheduleStatus.FAILED

    internal fun retry() {
        control.refresh()
        readAvailability()
    }

    internal fun readAvailability() {
        permission = control.permissionState()
        channel = control.notificationChannel()
        exactPermissionGranted = control.exactAlarmPermissionGranted()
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
        val exactPermission = state.exactPermissionGranted
        state.readAvailability()
        // 授权广播可能未送达；降级状态会让 exactAllowed 在授权前后仍为 false。
        // 原始授权独立检测，已有有效精确排期且权限未变时不要反复撤销/重排。
        val recoverFallback = state.exactPermissionGranted && !state.exactAllowed &&
            state.scheduleStatus == ReminderScheduleStatus.MAY_BE_DELAYED
        if (permission != state.permission || channel != state.channelEnabled ||
            exact != state.exactAllowed || exactPermission != state.exactPermissionGranted || recoverFallback
        ) {
            control.refresh()
            state.readAvailability()
        }
    }
    return state
}

private enum class ReminderEdit { TIME, ENABLE }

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
    revealSettings: suspend () -> Unit,
    modifier: Modifier = Modifier,
) {
    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillboxSectionTitle("服药提醒")
            ReminderFields(state, settings, revealSettings)
        }
    }
}

@Composable
internal fun ReminderFields(
    state: ReminderUiState,
    settings: ReminderSettings,
    revealSettings: suspend () -> Unit = {},
) {
    val control = state.control
    var message by rememberSaveable { mutableStateOf<String?>(null) }

    // 只在用户主动开启后定位，避免每次切到药盒页都滚到最下方。
    var reveal by remember { mutableStateOf(false) }
    LaunchedEffect(reveal, settings.enabled) {
        if (reveal && settings.enabled) {
            withFrameNanos { }
            revealSettings()
            reveal = false
        }
    }

    fun requestNotificationPermission() {
        control.requestPermission { result ->
            if (result == PermissionState.GRANTED) control.refresh()
            state.readAvailability()
            reveal = true
        }
    }

    fun afterSave(enabled: Boolean) {
        message = null
        state.readAvailability()
        if (enabled && state.permission == PermissionState.NOT_REQUESTED) {
            requestNotificationPermission()
        } else {
            reveal = enabled && !settings.enabled
        }
    }

    var editing by rememberSaveable { mutableStateOf<ReminderEdit?>(null) }
    editing?.let { mode ->
        ReminderTimeDialog(
            initial = settings.time ?: DEFAULT_REMINDER_TIME,
            enableAfter = mode == ReminderEdit.ENABLE,
            onDismiss = { editing = null },
            onConfirm = { time ->
                editing = null
                val targetEnabled = mode == ReminderEdit.ENABLE || settings.enabled
                val result = control.update(targetEnabled, time)
                if (result is WriteResult.Ok) {
                    afterSave(targetEnabled)
                } else {
                    message = "提醒时间保存失败，请重试。"
                }
            },
        )
    }

    val enabled = settings.enabled
    Row(
        modifier = Modifier
            .fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(
                value = enabled,
                role = Role.Switch,
                onValueChange = { checked ->
                    val result = control.update(checked, null)
                    if (result is WriteResult.Ok) {
                        afterSave(checked)
                    } else if (result == WriteResult.Error(WriteResult.Reason.INVALID_REMINDER_TIME)) {
                        editing = ReminderEdit.ENABLE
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
                text = when {
                    enabled && state.warning != null -> "已保存提醒设置，请检查下方提示"
                    enabled -> "已开启，点通知去打卡"
                    settings.time != null -> "已关闭，保留上次设置的时间"
                    else -> "开启时可选择提醒时间"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
        }
        Switch(checked = enabled, onCheckedChange = null)
    }

    HorizontalDivider(color = PillboxColor.Divider)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "编辑提醒时间") { editing = ReminderEdit.TIME },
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
                style = if (settings.time == null) MaterialTheme.typography.bodyMedium
                else MaterialTheme.typography.headlineMedium,
                color = if (settings.time == null) PillboxColor.OnSurfaceVariant else PillboxColor.Accent,
            )
        }
        Text(
            text = if (settings.time == null) "设置时间" else "修改",
            style = MaterialTheme.typography.labelLarge,
            color = PillboxColor.Accent,
        )
    }

    if (state.scheduleStatus == ReminderScheduleStatus.FAILED) {
        Text(
            text = "系统安排提醒未完成。",
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(
            onClick = state::retry,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("重试提醒")
        }
    }

    if (enabled && state.permission != PermissionState.GRANTED) {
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
            TextButton(onClick = control::openNotificationChannelSettings) {
                Text("去系统设置")
            }
        }
    } else if (enabled && !state.channelEnabled) {
        Text(
            text = "系统已关闭「每日提醒」通知渠道，服药提醒无法送达。",
            style = MaterialTheme.typography.bodyMedium,
            color = PillboxColor.OnSurfaceVariant,
        )
        TextButton(onClick = control::openNotificationChannelSettings) {
            Text("打开每日提醒渠道设置")
        }
    }

    if (enabled && state.permission == PermissionState.GRANTED && state.channelEnabled &&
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

    if (enabled && state.permission == PermissionState.GRANTED) {
        state.channel?.let { channel ->
            HorizontalDivider(color = PillboxColor.Divider)
            ReminderChannelControls(
                channelLabel = reminderChannelLabel(channel.sound, channel.vibration),
                onOpenSound = control::openNotificationChannelSettings,
                onTest = { control.sendTest().also { if (!it) state.readAvailability() } },
            )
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

private val DEFAULT_REMINDER_TIME: LocalTime = LocalTime.of(21, 0)

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
