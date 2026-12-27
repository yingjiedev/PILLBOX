package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.component.PillboxSegmented
import com.pillbox.core.designsystem.component.PillboxStatTile
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.component.PillboxTimerRing
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusMonthSummary
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.focus.RunningSession
import com.pillbox.core.model.focus.RunningState
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

/**
 * 专注页。
 *
 * 页面只负责展示与转发命令，计时状态与结算规则由专注模块持有。
 * 运行中的秒数由调用方每秒刷新。
 */
@Composable
fun FocusScreen(
    summary: FocusTodaySummary,
    sessions: List<FocusSession>,
    today: LocalDate,
    week: FocusWeekSummary,
    canGoNextWeek: Boolean,
    month: FocusMonthSummary,
    onSelectMonth: (YearMonth) -> Unit,
    historyDates: List<LocalDate>,
    historyDate: LocalDate,
    historySessions: List<FocusSession>,
    onStart: (Int?) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onFinish: (String) -> Unit,
    onCancel: (String) -> Unit,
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PillboxPageHeader(
            title = "专注时间",
            subtitle = "让心流如花般绽放 🌸",
            trailing = {
                PillboxStatusChip(
                    text = when {
                        running == null -> "${summary.sessionCount} 段"
                        running.state == RunningState.PAUSED -> "已暂停"
                        else -> "进行中"
                    },
                    containerColor = if (running == null) {
                        PillboxColor.AccentContainer.copy(alpha = 0.6f)
                    } else {
                        PillboxColor.FocusContainer
                    },
                    contentColor = if (running == null) {
                        PillboxColor.OnAccentContainer
                    } else {
                        PillboxColor.Focus
                    },
                )
            },
        )

        errorMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (running == null) {
            TimerCardIdle(
                summary = summary,
                onStart = onStart,
            )
        } else {
            TimerCardRunning(
                running = running,
                today = today,
                remainingSeconds = remaining,
                onPause = { onPause(running.id) },
                onResume = { onResume(running.id) },
                onFinish = { onFinish(running.id) },
                onCancel = { onCancel(running.id) },
            )
        }

        PillboxStatTile(
            label = "今日专注",
            value = formatDuration(summary.totalSeconds),
            footnote = "${summary.sessionCount} 段已完成",
            modifier = Modifier.fillMaxWidth(),
            dotColor = PillboxColor.FocusContainer,
        )

        FocusWeekCard(
            week = week,
            canGoNextWeek = canGoNextWeek,
            onPreviousWeek = onPreviousWeek,
            onNextWeek = onNextWeek,
        )

        val dateList = rememberLazyListState()
        val firstSession = remember { BringIntoViewRequester() }
        val scope = rememberCoroutineScope()
        FocusMonthCard(
            summary = month,
            currentMonth = YearMonth.from(today),
            onSelectMonth = onSelectMonth,
            onViewDay = { date ->
                // 重选同一天也要把已滑出屏幕的日期和第一段会话带回视野。
                val index = historyDates.indexOf(date)
                if (index >= 0) {
                    dateList.requestScrollToItem(index)
                    onSelectHistoryDate(date)
                    scope.launch { firstSession.bringIntoView() }
                }
            },
        )

        FocusHistoryCard(
            today = today,
            dates = historyDates,
            dateList = dateList,
            firstSessionModifier = Modifier.bringIntoViewRequester(firstSession),
            selectedDate = historyDate,
            sessions = historySessions,
            onSelectDate = onSelectHistoryDate,
            onEdit = onEditSession,
            onDelete = onDeleteSession,
        )

        TodaySessionsCard(
            sessions = sessions,
            summary = summary,
        )
    }
}

/** 未开始：模式切换、时长选择与开始按钮。 */
@Composable
private fun TimerCardIdle(
    summary: FocusTodaySummary,
    onStart: (Int?) -> Unit,
) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var presetMinutes by rememberSaveable { mutableIntStateOf(DEFAULT_MINUTES) }
    var customMinutesInput by rememberSaveable { mutableStateOf("") }
    val minutes = if (mode == 0) presetMinutes else customMinutesInput.toIntOrNull()
    val free = mode == 1 && customMinutesInput.isEmpty()
    val valid = free || (minutes != null && minutes in MIN_MINUTES..MAX_MINUTES)
    val targetSeconds = minutes?.times(60)

    PillboxCard {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PillboxSegmented(
                options = listOf("番茄专注", "自由计时"),
                selectedIndex = mode,
                onSelect = { mode = it },
            )

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                PillboxTimerRing(progress = IDLE_RING_PROGRESS) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = formatClockTime(targetSeconds ?: 0),
                            style = MaterialTheme.typography.displayLarge,
                            color = PillboxColor.Focus,
                        )
                        Text(
                            text = "专注计时",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PillboxColor.OnSurfaceVariant,
                        )
                    }
                }
            }

            if (mode == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PRESET_MINUTES.forEach { preset ->
                        MinutePill(
                            minutes = preset,
                            selected = presetMinutes == preset,
                            onClick = { presetMinutes = preset },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = customMinutesInput,
                    onValueChange = { input ->
                        customMinutesInput = input.filter { it.isDigit() }.take(3)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("自定义分钟（选填）") },
                    placeholder = { Text("留空时正计时") },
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
            }

            PillboxPrimaryButton(
                text = "开始专注",
                onClick = { onStart(targetSeconds) },
                enabled = valid,
            )

            Text(
                text = "结束后计入开始当天，取消的会话不计时。今天已完成 ${summary.sessionCount} 段。",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
            )
        }
    }
}

/** 一个时长选项。 */
@Composable
private fun MinutePill(
    minutes: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (selected) PillboxColor.FocusContainer else PillboxColor.Background)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$minutes 分钟",
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) PillboxColor.Focus else PillboxColor.OnSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** 运行中：圆环进度、计时与暂停、结束操作。 */
@Composable
private fun TimerCardRunning(
    running: RunningSession,
    today: LocalDate,
    remainingSeconds: Int?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
) {
    val paused = running.state == RunningState.PAUSED
    val target = running.targetSeconds
    val progress = if (target != null) {
        running.elapsedSeconds.toFloat() / target
    } else {
        0.6f
    }

    PillboxCard {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.Center) {
                PillboxTimerRing(progress = progress) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = formatClockTime(remainingSeconds ?: running.elapsedSeconds),
                            style = MaterialTheme.typography.displayLarge,
                            color = PillboxColor.Focus,
                        )
                        Text(
                            text = if (paused) "已暂停" else "专注计时",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PillboxColor.OnSurfaceVariant,
                        )
                    }
                }
            }

            if (target != null) {
                Text(
                    text = "目标 ${formatDuration(target)} · 已累计 ${formatDuration(running.elapsedSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillboxPrimaryButton(
                    text = if (paused) "继续" else "暂停",
                    onClick = if (paused) onResume else onPause,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .clip(CircleShape)
                        .background(PillboxColor.Background)
                        .clickable(onClick = onFinish),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (target == null) "结束" else "提前结束",
                        style = MaterialTheme.typography.titleMedium,
                        color = PillboxColor.OnAccentContainer,
                    )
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
                text = "结束后计入开始当天，取消不计入合计。",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
            )
        }
    }
}

/** 今日会话列表。 */
@Composable
private fun TodaySessionsCard(
    sessions: List<FocusSession>,
    summary: FocusTodaySummary,
) {
    PillboxCard {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "今日会话",
                style = MaterialTheme.typography.titleLarge,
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

/** 未开始时圆环的装饰进度：按设计稿保持接近满圈。 */
private const val IDLE_RING_PROGRESS = 0.72f

private const val DEFAULT_MINUTES = 25
private const val MIN_MINUTES = 1
private const val MAX_MINUTES = 180
private val PRESET_MINUTES = listOf(15, 25, 45, 60)
