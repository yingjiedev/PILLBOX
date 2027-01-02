package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.ReviewMonthNavigation
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.component.weekdayRangeLabel
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillMonthReview
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun PillMonthCard(
    review: PillMonthReview,
    onMonth: (YearMonth?) -> Unit,
    onSelect: (LocalDate) -> Unit,
    expanded: Boolean,
    onExpand: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentMonth = YearMonth.from(review.today)
    PillboxCard(modifier = modifier) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("药盒月度回顾", style = MaterialTheme.typography.titleMedium)
            ReviewMonthNavigation(
                value = review.month,
                currentMonth = currentMonth,
                // null 代表随本地时钟跟踪本月，不能把它固化成某个历史月份。
                onSelect = { target -> onMonth(target.takeUnless { it == currentMonth }) },
                actionLabel = "选择药盒回顾年月",
            )
            if (review.slots.isEmpty()) {
                Text("这个月没有服药计划。")
            } else {
                Text("已记录 ${review.recordedDays} 天 · 未记录 ${review.unrecordedDays} 天")
                if (review.notTakenDays > 0) {
                    Text("已服用 ${review.takenDays} 天 · 未服用 ${review.notTakenDays} 天")
                }
                Text("未来计划 ${review.futureDays} 天")
                Text(
                    "按计划日期统计到今天，未记录不代表漏服。",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceVariant,
                )
                TextButton(onClick = { onExpand(!expanded) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (expanded) "收起计划日历" else "查看计划日历")
                }
            }
        }
        if (expanded && review.slots.isNotEmpty()) {
            PillCalendar(review, onSelect)
            Text(
                "点有计划的日期查看药片详情。",
                modifier = Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PillCalendar(review: PillMonthReview, onSelect: (LocalDate) -> Unit) {
    val month = review.month
    val offset = month.atDay(1).dayOfWeek.value - 1
    val byDay = review.slots.associateBy { it.date.dayOfMonth }
    val style = MaterialTheme.typography.labelSmall
    val cellWidth = with(LocalDensity.current) { style.fontSize.toDp() * (if (review.notTakenDays > 0) 4.2f else 3.6f) }
    SevenColumnGrid(
        minCellWidth = cellWidth,
        selectedColumn = if (month == YearMonth.from(review.today)) review.today.dayOfWeek.value - 1 else null,
        columnRangeLabel = ::weekdayRangeLabel,
    ) {
        Row(Modifier.fillMaxWidth()) {
            "一二三四五六日".forEach {
                Text(it.toString(), Modifier.weight(1f), textAlign = TextAlign.Center, style = style)
            }
        }
        repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { column ->
                    val day = 7 * week + column + 1 - offset
                    val slot = byDay[day]
                    if (slot == null) {
                        Box(Modifier.weight(1f).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            if (day in 1..month.lengthOfMonth()) {
                                Text(day.toString(), Modifier.clearAndSetSemantics {}, color = PillboxColor.OnSurfaceMuted)
                            }
                        }
                    } else {
                        val status = slot.status(review.today)
                        val color = if (slot.log != null) PillboxColor.AccentContainer else PillboxColor.Surface
                        Column(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small).background(color)
                                .clickable(role = Role.Button) { onSelect(slot.date) }
                                .clearAndSetSemantics {
                                    contentDescription = "计划日 ${slot.date}，${slot.kind.label}，第 ${slot.index} 粒，$status"
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(day.toString(), style = MaterialTheme.typography.bodyMedium)
                            if (slot.notTaken) {
                                Text("−$status", style = style, color = PillboxColor.Accent)
                            } else {
                                Text(status, style = style)
                            }
                        }
                    }
                }
            }
        }
    }
}
