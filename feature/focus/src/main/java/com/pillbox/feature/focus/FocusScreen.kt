package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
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
            .focusBackground()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillboxPageHeader(
            title = "专注",
            modifier = Modifier.padding(horizontal = 6.dp),
            trailing = {
                PillboxStatusChip(
                    text = when {
                        running == null -> "${summary.sessionCount} 段"
                        running.state == RunningState.PAUSED -> "已暂停"
                        else -> "进行中"
                    },
                    containerColor = Color.White.copy(alpha = .68f),
                    contentColor = PillboxColor.Focus,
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
            IdleTimer(
                summary = summary,
                onStart = onStart,
            )
        } else {
            RunningTimer(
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

/** 渐变覆盖可见窗口，长度不随下方历史记录的条数改变。 */
private fun Modifier.focusBackground() = drawWithCache {
    val w = size.width
    val h = size.height
    val wash = Brush.verticalGradient(
        0f to Color.Transparent,
        .18f to Color(0xFFEEF0FF),
        .65f to Color(0xFFF3F4FF),
        1f to Color.Transparent,
    )
    val glow = Brush.radialGradient(
        listOf(Color(0x99CFD5FF), Color.Transparent),
        center = Offset(w * .96f, h * .14f),
        radius = (w * .84f).coerceAtLeast(1f),
    )
    val wave = Path().apply {
        moveTo(0f, h * .36f)
        cubicTo(w * .46f, h * .02f, w * .56f, h * .37f, w, h * .08f)
    }
    onDrawBehind {
        drawRect(wash)
        drawRect(glow)
        drawPath(wave, Color.White.copy(alpha = .65f), style = Stroke(1.dp.toPx()))
    }
}

/** 读数与状态都限制在游标内侧。大字号先扩大表盘，再按实际可用宽度缩放读数。 */
@Composable
private fun TimerDial(seconds: Int, progress: Float, paused: Boolean = false) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val scale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
        val diameter = minOf(maxWidth, 246.dp + 48.dp * (scale - 1f))
        // 游标最内侧距外沿 27 dp。内接矩形宽高比取 0.8 和 0.58，四角均在安全圆内。
        val inner = (diameter - 60.dp).coerceAtLeast(1.dp)
        PillboxTimerRing(progress = progress, modifier = Modifier.size(diameter)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(
                    text = formatClockTime(seconds),
                    modifier = Modifier.widthIn(max = inner * .8f).heightIn(max = inner * .38f),
                    style = MaterialTheme.typography.displayLarge.copy(
                        color = PillboxColor.OnSurface,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        lineHeight = 1.1.em,
                    ),
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 64.sp),
                    softWrap = false,
                    maxLines = 1,
                )
                BasicText(
                    text = if (paused) "已暂停" else "专注计时",
                    modifier = Modifier.widthIn(max = inner * .8f).heightIn(max = inner * .2f),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = PillboxColor.OnSurfaceVariant,
                        lineHeight = 1.35.em,
                    ),
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp),
                    softWrap = false,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 未开始：模式切换、时长选择与开始按钮。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdleTimer(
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth()
                .clip(CircleShape).background(Color.White.copy(alpha = .36f))
                .selectableGroup(),
        ) {
            listOf("番茄专注", "自由计时").forEachIndexed { index, label ->
                val active = mode == index
                Box(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                        .background(if (active) Color.White.copy(alpha = .85f) else Color.Transparent)
                        .selectable(selected = active, role = Role.Tab, onClick = { mode = index })
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) PillboxColor.OnFocusAction else PillboxColor.OnSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        TimerDial(seconds = targetSeconds ?: 0, progress = 0f)

        if (mode == 0) {
            BoxWithConstraints(Modifier.widthIn(max = 376.dp).fillMaxWidth()) {
                val minWidth = with(LocalDensity.current) { 14.sp.toDp() * 3.7f + 12.dp }
                val columns = if (maxWidth >= minWidth * 4 + 24.dp) 4 else 2
                FlowRow(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    maxItemsInEachRow = columns,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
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
            containerColor = PillboxColor.FocusAction,
            contentColor = PillboxColor.OnFocusAction,
            text = "开始专注",
            onClick = { onStart(targetSeconds) },
            enabled = valid,
            modifier = Modifier.widthIn(max = 296.dp),
        )

        Text(
            text = "结束后计入开始当天，取消的会话不计时。今天已完成 ${summary.sessionCount} 段。",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = PillboxColor.OnSurfaceMuted,
        )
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
            .background(if (selected) PillboxColor.FocusAction else Color.White.copy(alpha = .58f))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$minutes 分钟",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) PillboxColor.OnFocusAction else PillboxColor.OnSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** 运行中：圆环进度、计时与暂停、结束操作。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunningTimer(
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
        (running.elapsedSeconds % 60) / 60f
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TimerDial(
            seconds = remainingSeconds ?: running.elapsedSeconds,
            progress = progress,
            paused = paused,
        )

        if (target != null) {
            Text(
                text = "目标 ${formatDuration(target)} · 已累计 ${formatDuration(running.elapsedSeconds)}",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceVariant,
            )
        }

        BoxWithConstraints(Modifier.widthIn(max = 376.dp).fillMaxWidth()) {
            val buttonWidth = with(LocalDensity.current) { 17.sp.toDp() * 4 + 24.dp }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                maxItemsInEachRow = if (maxWidth >= buttonWidth * 2 + 10.dp) 2 else 1,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillboxPrimaryButton(
                    containerColor = PillboxColor.FocusAction,
                    contentColor = PillboxColor.OnFocusAction,
                    text = if (paused) "继续" else "暂停",
                    onClick = if (paused) onResume else onPause,
                    modifier = Modifier.weight(1f),
                )
                PillboxPrimaryButton(
                    containerColor = Color.White.copy(alpha = .8f),
                    contentColor = PillboxColor.OnFocusAction,
                    text = if (target == null) "结束" else "提前结束",
                    onClick = onFinish,
                    modifier = Modifier.weight(1f),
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

        TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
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

private const val DEFAULT_MINUTES = 25
private const val MIN_MINUTES = 1
private const val MAX_MINUTES = 180
private val PRESET_MINUTES = listOf(15, 25, 45, 60)
