package com.pillbox.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.focus.RunningSession
import com.pillbox.core.model.focus.RunningState
import java.time.LocalDate

/**
 * 专注页。
 *
 * 页面只负责展示与转发命令，计时状态与结算规则由专注模块持有。
 * 运行中的秒数由调用方每秒刷新；到达目标时长后自动结束一次。
 */
@Composable
fun FocusScreen(
    summary: FocusTodaySummary,
    sessions: List<FocusSession>,
    today: LocalDate,
    week: FocusWeekSummary,
    canGoNextWeek: Boolean,
    historyDates: List<LocalDate>,
    historyDate: LocalDate,
    historySessions: List<FocusSession>,
    onStart: (Int) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onSelectHistoryDate: (LocalDate) -> Unit,
    onEditSession: (FocusSession) -> Unit,
    onDeleteSession: (FocusSession) -> Unit,
    modifier: Modifier = Modifier,
    errorMessage: String? = null,
) {
    val running = summary.running
    val remaining = running?.targetSeconds?.minus(running.elapsedSeconds)

    // 到点自动结算；finish 本身可重复提交，不会二次入账。
    LaunchedEffect(running?.id, running?.state, remaining) {
        if (running?.state == RunningState.RUNNING && remaining != null && remaining <= 0) {
            onFinish()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillboxHeader(
            title = "专注",
            subtitle = "今日累计 ${formatDuration(summary.totalSeconds)}",
            trailing = {
                PillboxStatusChip(
                    text = when {
                        running == null -> "${summary.sessionCount} 段"
                        running.state == RunningState.PAUSED -> "已暂停"
                        else -> "进行中"
                    },
                    containerColor = if (running == null) {
                        PillboxColor.Background
                    } else {
                        PillboxColor.FocusContainer
                    },
                    contentColor = if (running == null) {
                        PillboxColor.OnSurfaceVariant
                    } else {
                        PillboxColor.Focus
                    },
                )
            },
        )

        PillboxCard {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                errorMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (running == null) {
                    IdleControls(onStart = onStart)
                } else {
                    RunningControls(
                        running = running,
                        today = today,
                        remainingSeconds = remaining,
                        onPause = onPause,
                        onResume = onResume,
                        onFinish = onFinish,
                        onCancel = onCancel,
                    )
                }
            }
        }

        FocusWeekCard(
            week = week,
            canGoNextWeek = canGoNextWeek,
            onPreviousWeek = onPreviousWeek,
            onNextWeek = onNextWeek,
        )

        FocusHistoryCard(
            dates = historyDates,
            selectedDate = historyDate,
            sessions = historySessions,
            onSelectDate = onSelectHistoryDate,
            onEdit = onEditSession,
            onDelete = onDeleteSession,
        )

        PillboxCard {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "今日会话",
                    style = MaterialTheme.typography.titleMedium,
                    color = PillboxColor.OnSurface,
                )
                if (sessions.isEmpty()) {
                    Text(
                        text = "今天还没有会话。完成一段后会显示在这里。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                } else {
                    sessions.forEach { session -> SessionRow(session) }
                }
                summary.carryOver?.let { carryOver ->
                    Text(
                        text = "上一段 ${formatDuration(carryOver.activeSeconds)} 开始于昨天，已计入昨日。",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillboxColor.OnSurfaceMuted,
                    )
                }
                if (sessions.any { it.status == FocusStatus.CANCELLED }) {
                    Text(
                        text = "已取消的会话不计入合计。",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillboxColor.OnSurfaceMuted,
                    )
                }
            }
        }
    }
}

/** 未开始时的时长选择。 */
@Composable
private fun IdleControls(onStart: (Int) -> Unit) {
    var minutesInput by rememberSaveable { mutableStateOf(DEFAULT_MINUTES.toString()) }
    val minutes = minutesInput.toIntOrNull()
    val valid = minutes != null && minutes in MIN_MINUTES..MAX_MINUTES

    Text(
        text = "选择时长",
        style = MaterialTheme.typography.titleMedium,
        color = PillboxColor.OnSurface,
    )
    // 两行两列，窄屏与放大字号下都不会挤出卡片。
    PRESET_MINUTES.chunked(2).forEach { rowPresets ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rowPresets.forEach { preset ->
                FilterChip(
                    selected = minutesInput == preset.toString(),
                    onClick = { minutesInput = preset.toString() },
                    label = { Text("$preset 分钟") },
                )
            }
        }
    }
    OutlinedTextField(
        value = minutesInput,
        onValueChange = { input ->
            minutesInput = input.filter { it.isDigit() }.take(3)
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("自定义分钟") },
        suffix = { Text("分钟") },
        singleLine = true,
        isError = !valid,
        supportingText = {
            if (!valid) {
                Text("请输入 $MIN_MINUTES–$MAX_MINUTES 分钟")
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    Button(
        onClick = { minutes?.let { onStart(it * 60) } },
        enabled = valid,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("开始专注")
    }
    Text(
        text = "结束后计入今日合计；中途取消不计入。",
        style = MaterialTheme.typography.bodySmall,
        color = PillboxColor.OnSurfaceMuted,
    )
}

/** 运行中或暂停中的计时与操作。 */
@Composable
private fun RunningControls(
    running: RunningSession,
    today: LocalDate,
    remainingSeconds: Int?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
) {
    val paused = running.state == RunningState.PAUSED
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = when {
                    paused -> "已暂停"
                    remainingSeconds != null -> "剩余"
                    else -> "已专注"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
            Text(
                text = formatClockTime(
                    if (remainingSeconds != null) remainingSeconds else running.elapsedSeconds,
                ),
                style = MaterialTheme.typography.displaySmall,
                fontFamily = FontFamily.Monospace,
                color = PillboxColor.Focus,
            )
        }
        PillboxStatusChip(
            text = if (paused) "已暂停" else "进行中",
            containerColor = PillboxColor.FocusContainer,
            contentColor = PillboxColor.Focus,
        )
    }

    val target = running.targetSeconds
    if (target != null) {
        LinearProgressIndicator(
            progress = {
                (running.elapsedSeconds.toFloat() / target).coerceIn(0f, 1f)
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "目标 ${formatDuration(target)} · 已累计 ${formatDuration(running.elapsedSeconds)}",
            style = MaterialTheme.typography.bodySmall,
            color = PillboxColor.OnSurfaceVariant,
        )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (paused) {
            Button(onClick = onResume, modifier = Modifier.weight(1f)) {
                Text("继续")
            }
        } else {
            OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f)) {
                Text("暂停")
            }
        }
        OutlinedButton(onClick = onFinish, modifier = Modifier.weight(1f)) {
            Text("提前结束")
        }
    }
    if (running.date != today) {
        Text(
            text = "开始于 ${running.date.monthValue} 月 ${running.date.dayOfMonth} 日，" +
                "跨午夜会话仍按开始日归属。",
            style = MaterialTheme.typography.bodySmall,
            color = PillboxColor.OnSurfaceMuted,
        )
    }
    TextButton(onClick = onCancel) {
        Text(
            text = "取消本次",
            color = MaterialTheme.colorScheme.error,
        )
    }
    Text(
        text = "结束会计入今日合计；取消不记录时长。",
        style = MaterialTheme.typography.bodySmall,
        color = PillboxColor.OnSurfaceMuted,
    )
}

/** 一条会话记录。 */
@Composable
private fun SessionRow(session: FocusSession) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = formatClock(session.startedAt, session.offsetMinutes),
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurface,
            )
            Text(
                text = if (session.status == FocusStatus.CANCELLED) {
                    "取消前 ${formatDuration(session.activeSeconds)}"
                } else {
                    formatDuration(session.activeSeconds)
                },
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceVariant,
            )
        }
        PillboxStatusChip(
            text = statusText(session),
            containerColor = when (session.status) {
                FocusStatus.COMPLETED -> PillboxColor.FocusContainer
                FocusStatus.CANCELLED -> PillboxColor.Background
                FocusStatus.RUNNING -> PillboxColor.AccentContainer
            },
            contentColor = when (session.status) {
                FocusStatus.COMPLETED -> PillboxColor.Focus
                FocusStatus.CANCELLED -> PillboxColor.OnSurfaceMuted
                FocusStatus.RUNNING -> PillboxColor.OnAccentContainer
            },
        )
    }
}

internal fun statusText(session: FocusSession): String = when (session.status) {
    FocusStatus.COMPLETED -> "已完成"
    FocusStatus.CANCELLED -> "已取消"
    FocusStatus.RUNNING -> "进行中"
}

/**
 * 按保存的本地偏移格式化时点。
 *
 * 时区变化后仍显示当时的钟点，而不是换算后的时间。
 */
internal fun formatClock(instant: java.time.Instant, offsetMinutes: Int): String {
    val time = java.time.OffsetDateTime.ofInstant(
        instant,
        java.time.ZoneOffset.ofTotalSeconds(offsetMinutes * 60),
    ).toLocalTime()
    // 只显示到分钟，与今日页的服用时点保持一致。
    return "%02d:%02d".format(time.hour, time.minute)
}

/** 计时器读数，`mm:ss` 或 `h:mm:ss`。 */
private fun formatClockTime(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val remainder = safe % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, remainder)
    } else {
        "%02d:%02d".format(minutes, remainder)
    }
}

/** 把秒数格式化为「小时 分钟」或「分钟」。 */
internal fun formatDuration(seconds: Int): String {
    val totalMinutes = seconds / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours 小时 $minutes 分钟"
        hours > 0 -> "$hours 小时"
        else -> "$minutes 分钟"
    }
}

private const val DEFAULT_MINUTES = 25
private const val MIN_MINUTES = 1
private const val MAX_MINUTES = 180
private val PRESET_MINUTES = listOf(15, 25, 45, 60)
