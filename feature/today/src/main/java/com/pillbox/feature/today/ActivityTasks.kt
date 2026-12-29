package com.pillbox.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusPreset
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.focus.RunningState
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.today.canStart

@Composable
internal fun PeriodTask(summary: PeriodTodaySummary, onOpen: () -> Unit, onRecord: () -> Unit) {
    val empty = summary == PeriodTodaySummary.NoRecord
    TaskRow(
        Icons.Outlined.WaterDrop, "经期", onOpen,
        summary = {
            when (summary) {
                PeriodTodaySummary.NoRecord -> Text("暂无记录")
                is PeriodTodaySummary.Bleeding -> {
                    Text("出血第 ${summary.dayIndex} 天")
                    Text("自 ${summary.startedOn}")
                }
                is PeriodTodaySummary.LastEnded -> {
                    val first = summary.startDate
                    val last = summary.endDate
                    Text("最近出血 ${summary.durationDays} 天")
                    Text(when {
                        first == last -> first.toString()
                        first.month == last.month && first.year == last.year ->
                            "${first.monthValue}月${first.dayOfMonth}日–${last.dayOfMonth}日"
                        else -> "$first 至 $last"
                    })
                }
            }
        },
    ) {
        TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = if (empty) onRecord else onOpen) {
            Text(if (empty) "记录出血" else "查看记录", style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Outlined.ChevronRight, null)
        }
    }
}

@Composable
internal fun FocusTask(summary: FocusTodaySummary, onOpen: () -> Unit, onStart: () -> Unit) {
    TaskRow(
        Icons.Outlined.Timer, "专注", onOpen,
        summary = { Text("今日 ${formatDuration(summary.totalSeconds)}") },
    ) {
        TextButton(
            modifier = Modifier.heightIn(min = 48.dp),
            onClick = if (summary.canStart) onStart else onOpen,
            colors = ButtonDefaults.textButtonColors(
                containerColor = if (summary.canStart) PillboxColor.PeriodContainer else Color.Transparent,
            ),
        ) {
            if (summary.canStart) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp))
                Text("开始 ${FocusPreset.QUICK_START_SECONDS / 60} 分钟",
                    Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleMedium)
            } else {
                Text(if (summary.running?.state == RunningState.PAUSED) "已暂停" else "进行中",
                    style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Outlined.ChevronRight, null)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusDetails(summary: FocusTodaySummary, week: FocusWeekSummary) {
    val weekly = if (week.isEmpty) {
        "本周还没有完成的专注记录"
    } else {
        "本周累计 ${formatDuration(week.totalSeconds)} · ${week.sessionCount} 段"
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("已完成 ${summary.sessionCount} 段会话", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        Text(weekly, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        summary.carryOver?.let {
            Text("上一段 ${formatDuration(it.activeSeconds)} 已计入昨日", style = MaterialTheme.typography.bodyMedium)
        }
    }
}


/** 把秒数格式化为「小时 分钟」或「分钟」。 */
fun formatDuration(seconds: Int): String {
    val totalMinutes = seconds / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours 小时 $minutes 分钟"
        hours > 0 -> "$hours 小时"
        else -> "$minutes 分钟"
    }
}
