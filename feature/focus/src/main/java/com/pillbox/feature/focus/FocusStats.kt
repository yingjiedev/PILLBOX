package com.pillbox.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusWeekSummary
import java.time.LocalDate

/**
 * 周统计卡。
 *
 * 显示所在周的累计时长与会话数，并写明统计口径：
 * 周一为一周的开始，跨午夜会话整段计入开始日，不在周界拆分。
 */
@Composable
internal fun FocusWeekCard(
    week: FocusWeekSummary,
    canGoNextWeek: Boolean,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillboxHeader(
                title = "周统计",
                subtitle = weekStartText(week.weekStart) + " 至 " + weekEndText(week.weekEnd),
                trailing = {
                    PillboxStatusChip(
                        text = if (week.isEmpty) "无记录" else week.sessionCount.toString() + " 段",
                        containerColor = PillboxColor.Background,
                        contentColor = PillboxColor.OnSurfaceVariant,
                    )
                },
            )
            if (week.isEmpty) {
                Text(
                    text = "这一周还没有完成的专注记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            } else {
                Text(
                    text = "本周累计 " + formatDuration(week.totalSeconds),
                    style = MaterialTheme.typography.titleMedium,
                    color = PillboxColor.Accent,
                )
                week.days.forEach { day ->
                    FocusDayRow(day.date, day.totalSeconds, day.sessionCount)
                }
            }
            // 口径说明：统计规则对用户可见，不只写在文档里。
            Text(
                text = "周一为一周的开始，共七天。跨午夜的一段会话整段计入开始日，" +
                    "不在周日与周一之间拆分；已取消的会话不计入。",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPreviousWeek, modifier = Modifier.weight(1f)) {
                    Text("上一周")
                }
                OutlinedButton(
                    onClick = onNextWeek,
                    enabled = canGoNextWeek,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("下一周")
                }
            }
        }
    }
}

/**
 * 一周里某一天的合计。
 *
 * 没有记录时显示「无记录」，与「0 分钟」区分开，读屏时听得出区别。
 */
@Composable
private fun FocusDayRow(date: LocalDate, totalSeconds: Int, sessionCount: Int) {
    val text = if (sessionCount == 0) {
        date.monthValue.toString() + " 月 " + date.dayOfMonth.toString() + " 日 · 无记录"
    } else {
        date.monthValue.toString() + " 月 " + date.dayOfMonth.toString() + " 日 · " +
            formatDuration(totalSeconds) + " · " + sessionCount.toString() + " 段"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (sessionCount == 0) {
                PillboxColor.OnSurfaceMuted
            } else {
                PillboxColor.OnSurface
            },
        )
    }
}

/** 周一的日期文案。 */
internal fun weekStartText(date: LocalDate): String =
    date.monthValue.toString() + " 月 " + date.dayOfMonth.toString() + " 日"

/** 周日的日期文案。 */
internal fun weekEndText(date: LocalDate): String =
    date.monthValue.toString() + " 月 " + date.dayOfMonth.toString() + " 日"
