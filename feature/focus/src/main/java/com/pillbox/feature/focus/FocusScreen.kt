package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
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
import java.time.format.DateTimeFormatter
import java.util.Locale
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
    onStart: (Int?) -> Boolean,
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
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val running = summary.running
    val remaining = running?.targetSeconds?.minus(running.elapsedSeconds)
    var mode by rememberSaveable { mutableIntStateOf(0) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val compact = LocalDensity.current.fontScale > 1.4f && maxHeight < 650.dp
        val diameter = minOf(maxWidth, if (compact) 228.dp else 400.dp, maxHeight * .62f)
            .coerceAtLeast(minOf(maxWidth - 28.dp, 226.dp))
        val spacing = if (maxHeight > 690.dp) 16.dp else 8.dp
        Column(
            modifier = Modifier.fillMaxSize().imePadding().verticalScroll(scrollState)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            FocusHeader(today, running == null, mode) { mode = it }

            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (running == null) {
                IdleTimer(
                    diameter = diameter,
                    mode = mode,
                    total = summary.totalSeconds,
                    onStart = { seconds ->
                        // 只响应本次成功启动。计时刷新、恢复页面和浏览历史均保留滚动位置。
                        if (onStart(seconds)) scope.launch { scrollState.scrollTo(0) }
                    },
                )
            } else {
                RunningTimer(
                    diameter = diameter,
                    running = running,
                    today = today,
                    remainingSeconds = remaining,
                    onPause = { onPause(running.id) },
                    onResume = { onResume(running.id) },
                    onFinish = { onFinish(running.id) },
                    onCancel = onCancel,
                )
            }

            TodaySessionsCard(sessions, summary)

            FocusWeekCard(
                week = week,
                canGoNextWeek = canGoNextWeek,
                onPreviousWeek = onPreviousWeek,
                onNextWeek = onNextWeek,
            )

            val dateList = rememberLazyListState()
            val firstSession = remember { BringIntoViewRequester() }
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
        }
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("M月d日  EEEE", Locale.CHINA)

@Composable
private fun FocusHeader(today: LocalDate, idle: Boolean, mode: Int, onMode: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val switchWidth = with(LocalDensity.current) { 14.sp.toDp() * 8 + 50.dp }
        val stack = with(LocalDensity.current) { maxWidth < switchWidth + 15.sp.toDp() * 8 }
        Column {
            PillboxPageHeader(
                title = "专注",
                subtitle = if (stack && idle) null else today.format(dayFormat),
                trailing = {
                    if (idle && !stack) ModeSwitch(mode, onMode, Modifier.widthIn(max = switchWidth))
                },
            )
            if (idle && stack) ModeSwitch(mode, onMode, Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun ModeSwitch(mode: Int, onMode: (Int) -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().clip(CircleShape)
            .background(Color.White.copy(alpha = .4f))
            .border(1.dp, Color.White.copy(alpha = .6f), CircleShape)
            .selectableGroup(),
    ) {
        listOf("番茄专注", "自由计时").forEachIndexed { index, label ->
            val active = mode == index
            Box(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                    .background(if (active) Color.White.copy(alpha = .9f) else Color.Transparent)
                    .selectable(selected = active, role = Role.Tab, onClick = { onMode(index) })
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) PillboxColor.OnAccentContainer else PillboxColor.OnSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 未开始：模式切换、时长选择与开始按钮。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdleTimer(
    diameter: Dp,
    mode: Int,
    total: Int,
    onStart: (Int?) -> Unit,
) {
    var presetMinutes by rememberSaveable { mutableIntStateOf(DEFAULT_MINUTES) }
    var customMinutesInput by rememberSaveable { mutableStateOf("") }
    val minutes = if (mode == 0) presetMinutes else customMinutesInput.toIntOrNull()
    val free = mode == 1 && customMinutesInput.isEmpty()
    val valid = free || (minutes != null && minutes in MIN_MINUTES..MAX_MINUTES)
    val targetSeconds = minutes?.takeIf { valid }?.times(60)
    val largeText = LocalDensity.current.fontScale > 1.4f

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val typing = mode == 1 && WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!typing) {
            FocusDial(
                diameter = diameter,
                clock = formatClockTime(targetSeconds ?: 0),
                label = if (free) "正计时" else "倒计时",
                // 大字时累计只在下方「今日专注」卡显示，避免表盘缩小后裁掉文字。
                detail = if (largeText) null else "今日已专注 ${formatDuration(total)}",
                durationMinutes = minutes?.takeIf { valid },
                onMinutes = if (mode == 1) { value -> customMinutesInput = value.toString() } else null,
            )
        }

        if (mode == 0) {
            BoxWithConstraints(Modifier.widthIn(max = 376.dp).fillMaxWidth()) {
                val minWidth = with(LocalDensity.current) { 16.sp.toDp() * 3.5f + 12.dp }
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
            val focus = LocalFocusManager.current
            val stepSize = if (largeText) 48.dp else 56.dp
            Row(Modifier.widthIn(max = 370.dp).fillMaxWidth().padding(vertical = if (typing) 0.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(if (largeText) 8.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val value = minutes ?: 0
                IconButton(
                    onClick = { customMinutesInput = if (value <= 1) "" else (value - 1).coerceAtMost(MAX_MINUTES).toString() },
                    enabled = value > 0,
                    modifier = Modifier.size(stepSize).background(Color.White, CircleShape),
                ) { Icon(Icons.Outlined.Remove, "减少一分钟", Modifier.size(30.dp)) }
                BasicTextField(
                    value = customMinutesInput,
                    onValueChange = { customMinutesInput = it.filter(Char::isDigit).take(3) },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                        .background(Color.White.copy(alpha = .78f), CircleShape)
                        .border(1.dp, if (valid) PillboxColor.Accent else MaterialTheme.colorScheme.error, CircleShape)
                        .semantics {
                            contentDescription = "自定义分钟，留空正计时"
                            if (!valid) error("请输入 1–180 分钟")
                        },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        textAlign = if (free) TextAlign.Center else TextAlign.End,
                        color = PillboxColor.Accent,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    decorationBox = { field ->
                        Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                            if (free) Text("正计时", color = PillboxColor.Accent)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                val numberWidth = with(LocalDensity.current) { 20.sp.toDp() * 2.1f }
                                Box(Modifier.weight(1f, fill = false).widthIn(max = numberWidth)) { field() }
                                if (!free) {
                                    // 先按系统字号给两个汉字留足宽度，数字输入再使用剩余空间。
                                    val unitStyle = if (largeText) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium
                                    val unitWidth = with(LocalDensity.current) { unitStyle.fontSize.toDp() * 2 + 4.dp }
                                    Text(
                                        "分钟",
                                        Modifier.padding(start = 4.dp).width(unitWidth),
                                        style = unitStyle,
                                        color = PillboxColor.Accent,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    },
                )
                IconButton(
                    onClick = { customMinutesInput = (value + 1).toString() },
                    enabled = value < MAX_MINUTES,
                    modifier = Modifier.size(stepSize).background(Color.White, CircleShape),
                ) { Icon(Icons.Outlined.Add, "增加一分钟", Modifier.size(30.dp)) }
            }
            if (!valid || typing || free) Text(
                if (!valid) "请输入 1–180 分钟" else "点中间输入 1–180 分钟，留空正计时",
                style = MaterialTheme.typography.bodyMedium,
                color = if (valid) PillboxColor.OnSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }

        PillboxPrimaryButton(
            containerColor = PillboxColor.Action,
            contentColor = PillboxColor.OnAction,
            text = "开始专注",
            onClick = { onStart(targetSeconds) },
            enabled = valid,
            modifier = Modifier.widthIn(max = 376.dp).fillMaxWidth().padding(horizontal = 5.dp)
                .border(1.dp, Color.White, CircleShape),
        )

        Text(
            text = "专注时长计入开始当天。",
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
            .background(if (selected) Color.White.copy(alpha = .86f) else Color.Transparent)
            .border(1.dp, if (selected) PillboxColor.Progress else Color.Transparent, CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$minutes 分钟",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) PillboxColor.OnAccentContainer else PillboxColor.OnSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** 运行中：圆环进度、计时与暂停、结束操作。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunningTimer(
    diameter: Dp,
    running: RunningSession,
    today: LocalDate,
    remainingSeconds: Int?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onCancel: (String) -> Unit,
) {
    val paused = running.state == RunningState.PAUSED
    val target = running.targetSeconds
    val detail = if (target != null) "目标 ${formatDuration(target)}" else "自由计时"
    val largeText = LocalDensity.current.fontScale > 1.4f
    var discardId by rememberSaveable(running.id) { mutableStateOf<String?>(null) }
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
        FocusDial(
            diameter = diameter,
            clock = formatClockTime(remainingSeconds ?: running.elapsedSeconds),
            label = when {
                paused -> "已暂停"
                target == null -> "正计时"
                else -> "剩余时间"
            },
            detail = if (largeText) null else detail,
            progress = progress,
        )
        if (largeText) {
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        }

        BoxWithConstraints(Modifier.widthIn(max = 376.dp).fillMaxWidth()) {
            val buttonWidth = with(LocalDensity.current) { 17.sp.toDp() * 5 + 24.dp }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                maxItemsInEachRow = if (maxWidth >= buttonWidth * 2 + 10.dp) 2 else 1,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillboxPrimaryButton(
                    containerColor = PillboxColor.Action,
                    contentColor = PillboxColor.OnAction,
                    text = if (paused) "继续" else "暂停",
                    onClick = if (paused) onResume else onPause,
                    modifier = Modifier.weight(1f),
                )
                PillboxPrimaryButton(
                    containerColor = Color.White.copy(alpha = .8f),
                    contentColor = PillboxColor.OnAction,
                    text = "结束并计入",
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

        TextButton(onClick = { discardId = running.id }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(
                text = "放弃本次",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    // 到点自动结算或换到另一段会话后，旧确认框及其回调都不能放弃新会话。
    val pendingId = discardId
    if (pendingId != null && pendingId == running.id) {
        AlertDialog(
            onDismissRequest = { discardId = null },
            title = { Text("放弃这次专注？") },
            text = {
                Text(
                    "已专注 ${formatElapsed(running.elapsedSeconds)}。放弃后会标为已取消，不计入统计，也不能改为已完成。",
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        discardId = null
                        onCancel(pendingId)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("确认放弃", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                val back = remember { FocusRequester() }
                val inputMode = LocalInputModeManager.current
                LaunchedEffect(Unit) {
                    if (inputMode.inputMode == InputMode.Keyboard) back.requestFocus()
                }
                TextButton(
                    onClick = { discardId = null },
                    modifier = Modifier.focusRequester(back).heightIn(min = 48.dp),
                ) { Text("返回计时") }
            },
        )
    }
}

/** 确认放弃和回看取消记录时都精确到秒。 */
internal fun formatElapsed(seconds: Int): String = when {
    seconds < 60 -> "$seconds 秒"
    seconds % 60 == 0 -> formatDuration(seconds)
    else -> "${formatDuration(seconds)} ${seconds % 60} 秒"
}

/** 今日会话列表。 */
@OptIn(ExperimentalLayoutApi::class)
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
            FlowRow(
                modifier = Modifier.fillMaxWidth().semantics { isTraversalGroup = true },
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("今日专注", style = MaterialTheme.typography.titleLarge)
                Text("${summary.sessionCount} 段已完成", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceMuted)
                Text(formatDuration(summary.totalSeconds), style = MaterialTheme.typography.titleLarge)
            }
            if (sessions.isEmpty()) {
                Text(
                    text = "今天还没有会话。完成一段后会显示在这里。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            } else {
                val latest = remember(sessions) { sessions.sortedByDescending { it.startedAt } }
                var expanded by remember(sessions) { mutableStateOf(false) }
                latest.take(if (expanded) latest.size else 3).forEach { session ->
                    val active = summary.running?.takeIf { it.id == session.id }
                    SessionRow(session, active?.elapsedSeconds ?: session.activeSeconds)
                }
                if (latest.size > 3) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "收起今日时段" else "查看今天全部 ${latest.size} 段")
                    }
                }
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

/** 一个时段只占用一个读屏焦点，与当天合计分开。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionRow(session: FocusSession, seconds: Int) {
    val cancelled = session.status == FocusStatus.CANCELLED
    FlowRow(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).background(if (cancelled) PillboxColor.OnSurfaceMuted else PillboxColor.Accent, CircleShape))
            Text(formatClock(session.startedAt, session.offsetMinutes), style = MaterialTheme.typography.bodyLarge)
        }
        Text(
            text = if (cancelled) "取消前 ${formatElapsed(seconds)}" else formatDuration(seconds),
            style = MaterialTheme.typography.bodyMedium,
            color = PillboxColor.OnSurfaceVariant,
        )
        Text(
            text = statusText(session),
            style = MaterialTheme.typography.bodyMedium,
            color = if (cancelled) PillboxColor.OnSurfaceMuted else PillboxColor.Accent,
        )
    }
}

internal fun statusText(session: FocusSession): String = when (session.status) {
    FocusStatus.COMPLETED -> "已完成"
    FocusStatus.CANCELLED -> "已取消"
    FocusStatus.RUNNING -> if (session.paused) "已暂停" else "进行中"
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
