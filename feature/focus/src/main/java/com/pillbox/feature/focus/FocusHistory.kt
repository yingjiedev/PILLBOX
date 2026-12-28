package com.pillbox.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.CalendarDateField
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusSessionEdit
import java.time.LocalDate

/**
 * 历史会话卡。
 *
 * 上半部分列出有记录的日期，选中后展示该日的会话明细：
 * 开始与结束时间、时长与状态。明细支持更正归属日与时长，也可以删除整段会话。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusHistoryCard(
    today: LocalDate,
    dates: List<LocalDate>,
    dateList: LazyListState,
    firstSessionModifier: Modifier,
    selectedDate: LocalDate,
    sessions: List<FocusSession>,
    onSelectDate: (LocalDate) -> Unit,
    onEdit: (FocusSession) -> Unit,
    onDelete: (FocusSession) -> Unit,
    modifier: Modifier = Modifier,
) {
    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            var showJump by rememberSaveable(dates.isEmpty()) { mutableStateOf(false) }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    PillboxSectionTitle("历史会话")
                    Text(
                        text = if (dates.isEmpty()) "还没有历史记录" else "共 ${dates.size} 天有记录",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
                if (dates.isNotEmpty()) {
                    TextButton(onClick = { showJump = true }) { Text("定位日期") }
                }
            }
            if (dates.isEmpty()) {
                Text(
                    text = "完成一段专注后，这里会按日期列出历史记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            } else {
                HistoryDates(dateList, dates, selectedDate, onSelectDate)
                if (showJump) {
                    HistoryDateDialog(
                        today = today,
                        dates = dates,
                        onDismiss = { showJump = false },
                        onSelect = { date ->
                            showJump = false
                            // 手动滑走后再次定位同一天，选中值不会产生变化。
                            if (date == selectedDate) dateList.requestScrollToItem(dates.indexOf(date))
                            onSelectDate(date)
                        },
                    )
                }
                HorizontalDivider(color = PillboxColor.Divider)
                if (sessions.isEmpty()) {
                    Text(
                        text = "这一天还没有会话。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                } else {
                    sessions.forEachIndexed { index, session ->
                        HistorySessionRow(
                            session = session,
                            modifier = if (index == 0) firstSessionModifier else Modifier,
                            onEdit = { onEdit(session) },
                            onDelete = { onDelete(session) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryDates(
    state: LazyListState,
    dates: List<LocalDate>,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
) {
    // 跳转和删空后的回退都跟随外部选中日，直接点选完整可见的日期时保持列表位置。
    LaunchedEffect(selectedDate, dates) {
        val layout = state.layoutInfo
        val visible = layout.visibleItemsInfo.any {
            it.key == selectedDate.toEpochDay() && it.offset >= layout.viewportStartOffset &&
                it.offset + it.size <= layout.viewportEndOffset
        }
        if (!visible) {
            val index = dates.indexOf(selectedDate)
            if (index >= 0) state.scrollToItem(index)
        }
    }
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().testTag(HISTORY_DATES_TAG),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(dates, key = { it.toEpochDay() }) { date ->
            val selected = date == selectedDate
            FilterChip(
                selected = selected,
                onClick = { onSelectDate(date) },
                modifier = Modifier.semantics {
                    contentDescription = "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
                },
                label = {
                    Column(
                        modifier = Modifier.padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("${date.year}年", style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = "${date.monthValue}/${date.dayOfMonth}",
                            textDecoration = if (selected) TextDecoration.Underline else null,
                        )
                    }
                },
            )
        }
    }
}

/** 历史会话的一行：时间、时长、状态，以及更正与删除入口。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistorySessionRow(
    session: FocusSession,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = formatClock(session.startedAt, session.offsetMinutes) + " – " +
                        formatClockEnd(session),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurface,
                )
                Text(
                    text = if (session.status == FocusStatus.CANCELLED) {
                        "取消前 " + formatDuration(session.activeSeconds)
                    } else {
                        formatDuration(session.activeSeconds) +
                            (session.targetSeconds?.let { " · 目标 " + formatDuration(it) } ?: "")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
            PillboxStatusChip(
                text = statusText(session),
                containerColor = when (session.status) {
                    FocusStatus.COMPLETED -> PillboxColor.AccentContainer
                    FocusStatus.CANCELLED -> PillboxColor.Background
                    FocusStatus.RUNNING -> PillboxColor.AccentContainer
                },
                contentColor = when (session.status) {
                    FocusStatus.COMPLETED -> PillboxColor.Accent
                    FocusStatus.CANCELLED -> PillboxColor.OnSurfaceMuted
                    FocusStatus.RUNNING -> PillboxColor.OnAccentContainer
                },
            )
        }
        // 已完成的会话可更正也可删除；已取消的会话不能更正，但仍可删除。
        if (session.status != FocusStatus.RUNNING) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (session.status == FocusStatus.COMPLETED) {
                    TextButton(onClick = onEdit) { Text("更正") }
                }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

/**
 * 更正会话的对话框。
 *
 * 只开放归属日与累计时长两项；运行中与已取消的会话没有更正入口。
 */
@Composable
fun SessionEditorDialog(
    session: FocusSession,
    maxDate: LocalDate,
    onClose: () -> Unit,
    onSave: (FocusSessionEdit) -> Unit,
) {
    var dateText by rememberSaveable(session.id) { mutableStateOf(session.date.toString()) }
    // 时长按分钟取整显示；用户没改这一项时保留原有秒数，不把不足一分钟的余数抹掉。
    val originalMinutes = session.activeSeconds / 60
    var minutesText by rememberSaveable(session.id) {
        mutableStateOf(originalMinutes.toString())
    }
    var error by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    val date = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
    val minutes = minutesText.toIntOrNull()

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("更正会话") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("原记录 · ${session.date} · ${formatDuration(session.activeSeconds)}")
                CalendarDateField(
                    label = "计入哪一天",
                    value = dateText,
                    fallback = minOf(session.date, maxDate),
                    maximum = maxDate,
                    onValueChange = {
                        dateText = it
                        error = null
                    },
                )
                OutlinedTextField(
                    value = minutesText,
                    onValueChange = {
                        minutesText = it.filter { ch -> ch.isDigit() }.take(4)
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("专注时长") },
                    suffix = { Text("分钟") },
                    supportingText = { Text("1–" + MAX_EDIT_MINUTES + " 分钟") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    date == null -> "请输入有效日期，格式为 YYYY-MM-DD。"
                    date > maxDate -> "归属日期不能晚于今天。"
                    // 未改动时长时保留原值，不足一分钟的会话也能只改归属日。
                    minutes == null -> "请输入 1 至 " + MAX_EDIT_MINUTES + " 之间的时长。"
                    minutes == originalMinutes -> null
                    minutes !in 1..MAX_EDIT_MINUTES ->
                        "请输入 1 至 " + MAX_EDIT_MINUTES + " 之间的时长。"
                    else -> null
                }
                if (error == null) {
                    onSave(
                        FocusSessionEdit(
                            id = session.id,
                            date = date!!,
                            activeSeconds = if (minutes == originalMinutes) {
                                session.activeSeconds
                            } else {
                                minutes!! * 60
                            },
                        ),
                    )
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

/** 删除会话的确认对话框。 */
@Composable
fun DeleteSessionDialog(
    session: FocusSession,
    onClose: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("删除这段会话") },
        text = {
            Text("删除后这段会话不再计入日、周和月统计，且无法撤销。")
        },
        confirmButton = {
            // 确认按钮与列表里的「删除」入口用不同文案，避免读屏与点击时混淆。
            TextButton(onClick = {
                onConfirm()
                onClose()
            }) { Text("确认删除") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

/** 结束时刻文案；没有结束点时按开始点加累计时长兜底。 */
private fun formatClockEnd(session: FocusSession): String {
    val ended = session.displayEndedAt ?: return "—"
    return formatClock(ended, session.offsetMinutes)
}

/** 历史日期列表的测试标记；测试要靠它横向滚动到不在首屏的日期。 */
private const val HISTORY_DATES_TAG = "focus-history-dates"

private const val MAX_EDIT_MINUTES = 1440
