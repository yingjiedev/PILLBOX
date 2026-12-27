package com.pillbox.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusMonthSummary
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusMonthCard(
    summary: FocusMonthSummary,
    currentMonth: YearMonth,
    onSelectMonth: (YearMonth) -> Unit,
    onViewDay: (LocalDate) -> Unit,
) {
    val month = summary.month
    PillboxCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillboxSectionTitle("月统计")
            Text(
                text = "${month.year} 年 ${month.monthValue} 月",
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium,
                color = PillboxColor.OnSurface,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = { onSelectMonth(month.minusMonths(1)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    enabled = month > YearMonth.of(1, 1),
                ) { Text("上个月") }
                TextButton(
                    onClick = { onSelectMonth(currentMonth) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    enabled = month != currentMonth,
                ) { Text("回到本月") }
                TextButton(
                    onClick = { onSelectMonth(month.plusMonths(1)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    enabled = month < currentMonth,
                ) { Text("下个月") }
            }
            if (summary.isEmpty) {
                Text(
                    text = "这个月还没有完成的专注记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            } else {
                Text(
                    text = "月累计 ${formatDuration(summary.totalSeconds)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = PillboxColor.Focus,
                )
                Text(
                    text = "完成 ${summary.sessionCount} 段 · 活跃 ${summary.activeDayCount} 天",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurface,
                )
            }
            Text(
                text = "只统计已完成的会话，跨午夜或跨月都算在开始日。同一天完成多段只算一个活跃日。",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
            )
            if (!summary.isEmpty) {
                Text(
                    text = "选择活跃日查看当天会话",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    summary.activeDays.forEach { day ->
                        val date = day.date
                        OutlinedButton(
                            onClick = { onViewDay(date) },
                            modifier = Modifier.heightIn(min = 48.dp).semantics {
                                contentDescription = "查看${date.year}年${date.monthValue}月${date.dayOfMonth}日的会话，" +
                                    "已完成 ${day.sessionCount} 段"
                            },
                        ) { Text("${date.dayOfMonth} 日") }
                    }
                }
            }
        }
    }
}
