package com.pillbox.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusGoal
import com.pillbox.core.model.focus.FocusPreset
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.focus.RunningState
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.today.canStart
import java.time.LocalDate

@Composable
internal fun PeriodTask(
    modifier: Modifier,
    summary: PeriodTodaySummary,
    today: LocalDate,
    onOpen: () -> Unit,
    onRecord: () -> Unit,
) {
    fun day(date: LocalDate): String {
        val year = if (date.year == today.year) "" else "${date.year}年"
        return "$year${date.monthValue}月${date.dayOfMonth}日"
    }
    val empty = summary == PeriodTodaySummary.NoRecord
    ActivityCard(
        modifier, EntrySymbol.Period, "经期", onOpen,
        summary = {
            when (summary) {
                PeriodTodaySummary.NoRecord -> Text("暂无出血记录")
                is PeriodTodaySummary.Bleeding -> {
                    Text("出血第 ${summary.dayIndex} 天")
                    Text("${day(summary.startedOn)}开始")
                }
                is PeriodTodaySummary.LastEnded -> {
                    val first = summary.startDate
                    val last = summary.endDate
                    Text("最近出血 ${summary.durationDays} 天")
                    Text(when {
                        first == last -> day(first)
                        first.month == last.month && first.year == last.year ->
                            "${day(first)}–${last.dayOfMonth}日"
                        else -> "${day(first)} 至 ${day(last)}"
                    })
                }
            }
        },
    ) {
        TaskLink(
            if (empty) "记录出血" else "查看记录", if (empty) onRecord else onOpen,
            Icons.Outlined.ChevronRight, Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun FocusTask(
    modifier: Modifier,
    summary: FocusTodaySummary,
    dailyGoal: FocusGoal,
    onOpen: () -> Unit,
    onStart: () -> Unit,
) {
    ActivityCard(
        modifier, EntrySymbol.Focus, "专注", onOpen,
        summary = {
            if (dailyGoal.enabled) {
                val progress = dailyGoal.progress(summary)
                Text(progress.dailyLabel, Modifier.testTag("today-goal-total"))
                Text(progress.statusLabel, Modifier.testTag("today-goal-status"))
            } else {
                if (summary.canStart) Text("本次 ${FocusPreset.QUICK_START_SECONDS / 60} 分钟")
                Text("今日 ${formatDuration(summary.totalSeconds)}")
            }
        },
    ) {
        if (summary.canStart) {
            TaskLink("开始专注", onStart, Icons.Outlined.PlayArrow, Modifier.fillMaxWidth())
        } else {
            val label = if (summary.running?.state == RunningState.PAUSED) "已暂停" else "进行中"
            TaskLink(label, onOpen, Icons.Outlined.ChevronRight, Modifier.fillMaxWidth())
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
