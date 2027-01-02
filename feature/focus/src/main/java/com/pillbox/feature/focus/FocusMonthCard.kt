package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.FirstPickerMonth
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.component.YearMonthPickerButton
import com.pillbox.core.designsystem.component.weekdayRangeLabel
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusDayStat
import com.pillbox.core.model.focus.FocusMonthSummary
import com.pillbox.core.model.period.MonthGrid
import java.time.LocalDate
import java.time.YearMonth

private const val WEEKDAYS = "一二三四五六日"
private val heatColors = listOf(Color(0xFFFCE4EF), Color(0xFFFAD5E7), Color(0xFFF6C1DC), Color(0xFFEEA7CA))

@Composable
internal fun FocusMonth(
    summary: FocusMonthSummary,
    today: LocalDate,
    selectedDate: LocalDate?,
    historyDates: List<LocalDate>,
    filtered: Boolean,
    onSelectMonth: (YearMonth) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    details: @Composable () -> Unit,
) {
    val month = summary.month
    val current = YearMonth.from(today)
    val selection = selectedDate?.takeIf { YearMonth.from(it) == month }
    val stats = remember(summary) { summary.activeDays.associateBy { it.date } }
    val dates = remember(historyDates) { historyDates.toSet() }

    Column(Modifier.fillMaxWidth()) {
        MonthControls(month, current, onSelectMonth)
        Box(Modifier.padding(horizontal = 8.dp)) {
            ReviewTotal(summary.totalSeconds, summary.sessionCount, summary.activeDayCount, monthly = true, filtered = filtered)
        }
        Spacer(Modifier.height(8.dp))
        MonthHeatmap(month, today, selection, stats, dates, onSelectDate)
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (month != current) {
                TextButton(onClick = { onSelectMonth(current) }) { Text("回到本月") }
            }
            Spacer(Modifier.weight(1f))
            HeatLegend()
        }
        if (selection != null) {
            DayDetails(selection, stats[selection], details)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthControls(month: YearMonth, current: YearMonth, onSelect: (YearMonth) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        YearMonthPickerButton(
            value = month,
            onSelect = onSelect,
            maximum = current,
            actionLabel = "选择专注统计年月",
        )
        Row {
            IconButton(modifier = Modifier.size(48.dp), enabled = month > FirstPickerMonth, onClick = { onSelect(month.minusMonths(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月")
            }
            IconButton(modifier = Modifier.size(48.dp), enabled = month < current, onClick = { onSelect(month.plusMonths(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月")
            }
        }
    }
}

@Composable
private fun MonthHeatmap(
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate?,
    stats: Map<LocalDate, FocusDayStat>,
    dates: Set<LocalDate>,
    onSelect: (LocalDate) -> Unit,
) {
    val grid = remember(month) { MonthGrid(month) }
    val maxSeconds = stats.values.maxOfOrNull { it.totalSeconds } ?: 0
    SevenColumnGrid(
        selectedColumn = selected?.dayOfWeek?.value?.minus(1),
        columnRangeLabel = ::weekdayRangeLabel,
    ) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            WEEKDAYS.forEach { name ->
                Text(
                    text = name.toString(),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Column(Modifier.selectableGroup().semantics { collectionInfo = CollectionInfo(grid.rows, 7) }) {
            repeat(grid.rows) { row ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { column ->
                        val date = grid.dateAt(row, column)
                        if (date == null) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            HeatDay(
                                date = date,
                                enabled = date <= today || date in dates,
                                selected = date == selected,
                                hasRecord = date in dates,
                                stat = stats[date],
                                maxSeconds = maxSeconds,
                                onClick = { onSelect(date) },
                                modifier = Modifier.weight(1f).semantics {
                                    collectionItemInfo = CollectionItemInfo(row, 1, column, 1)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatDay(
    date: LocalDate,
    enabled: Boolean,
    selected: Boolean,
    hasRecord: Boolean,
    stat: FocusDayStat?,
    maxSeconds: Int,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val seconds = stat?.totalSeconds ?: 0
    // 将当月最长单日时长等分为四档。取消、计时中或零秒仍可查阅，不给它们画出正时长。
    val fill = when {
        selected -> PillboxColor.JournalAction
        seconds > 0 -> heatColors[((seconds - 1L) * heatColors.size / maxSeconds).toInt()]
        else -> Color.Transparent
    }
    val ink = when {
        selected -> Color.White
        !enabled -> PillboxColor.OnSurfaceMuted.copy(alpha = .55f)
        hasRecord -> PillboxColor.JournalDate
        else -> PillboxColor.OnSurface
    }
    Box(
        modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
                stateDescription = when {
                    !enabled -> "未来日期"
                    stat != null -> "已完成 ${stat.sessionCount} 段，共 ${formatReviewDuration(seconds)}"
                    hasRecord -> "有记录，尚无已完成的专注"
                    else -> "无记录"
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).heightIn(min = 34.dp)
                .background(fill, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                date.dayOfMonth.toString(),
                modifier = Modifier.clearAndSetSemantics { },
                style = MaterialTheme.typography.bodyLarge,
                color = ink,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        }
        if (hasRecord && seconds == 0) {
            Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp)
                .size(4.dp).background(PillboxColor.JournalAction, CircleShape))
        }
    }
}

@Composable
private fun HeatLegend() {
    Row(
        Modifier.heightIn(min = 32.dp).clearAndSetSemantics { contentDescription = "颜色越深，当日专注越久" },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("少", style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
        heatColors.forEach { color -> Spacer(Modifier.size(14.dp).background(color, RoundedCornerShape(3.dp))) }
        Text("多", style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDetails(date: LocalDate, stat: FocusDayStat?, details: @Composable () -> Unit) {
    Spacer(Modifier.fillMaxWidth().height(20.dp).drawWithCache {
        val x = size.width / 2
        val y = size.height / 2
        val radius = 9.dp.toPx()
        val path = Path().apply {
            moveTo(0f, y)
            lineTo(x - radius, y)
            cubicTo(x - radius / 2, y, x - radius / 2, y + radius / 2, x, y + radius / 2)
            cubicTo(x + radius / 2, y + radius / 2, x + radius / 2, y, x + radius, y)
            lineTo(size.width, y)
        }
        val stroke = Stroke(1.dp.toPx())
        onDrawBehind { drawPath(path, PillboxColor.JournalRose.copy(alpha = .35f), style = stroke) }
    })
    Column(
        Modifier.fillMaxWidth().background(Color.White.copy(alpha = .84f), MaterialTheme.shapes.large)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        FlowRow(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${date.monthValue}月${date.dayOfMonth}日  周${WEEKDAYS[date.dayOfWeek.value - 1]}",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = PillboxColor.OnSurface,
            )
            if (stat != null) {
                Text(
                    "${stat.sessionCount} 段 · ${formatReviewDuration(stat.totalSeconds)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
        }
        details()
    }
}
