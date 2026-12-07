package com.pillbox.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.FocusModule
import com.pillbox.core.model.contract.PeriodModule
import com.pillbox.core.model.medbox.PillTodaySummary

/**
 * 今日页。
 *
 * 今日页不拥有状态：每次渲染从三个模块读摘要，
 * 动作转给提供方模块（见 Issue #9）。
 */
@Composable
fun TodayScreen(
    pillSummary: PillTodaySummary,
    period: PeriodModule,
    focus: FocusModule,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val periodSummary = period.todaySummary()
    val focusSummary = focus.todaySummary()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillboxHeader(
            title = "今日",
            subtitle = "服药、经期与专注的当天摘要",
            trailing = {
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "设置",
                    )
                }
            },
        )

        MedicationCard(pillSummary)
        PeriodCard(periodSummary)
        FocusCard(focusSummary)
    }
}

/** 服药卡：今日药片、类型、提醒时间和记录状态。 */
@Composable
private fun MedicationCard(summary: PillTodaySummary) {
    PillboxCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (summary) {
                PillTodaySummary.NotConfigured -> {
                    PillboxHeader(
                        title = "服药",
                        subtitle = "还没有设置药板",
                        trailing = {
                            PillboxStatusChip(
                                text = "未设置",
                                containerColor = PillboxColor.Background,
                                contentColor = PillboxColor.OnSurfaceVariant,
                            )
                        },
                    )
                    Text(
                        text = "设置药板后，这里会显示今天的药片与提醒时间。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }

                PillTodaySummary.NoPlanForToday -> {
                    PillboxHeader(title = "服药", subtitle = "今天没有计划")
                }

                is PillTodaySummary.Configured -> {
                    val state = summary.state
                    val taken = state.record is com.pillbox.core.model.medbox.PillRecordState.Taken
                    PillboxHeader(
                        title = "服药",
                        subtitle = "第 ${state.pillIndex} 粒 · ${state.pillKind.label}",
                        trailing = {
                            PillboxStatusChip(
                                text = if (taken) "已服用" else "未记录",
                                containerColor = if (taken) {
                                    PillboxColor.AccentContainer
                                } else {
                                    PillboxColor.FocusContainer
                                },
                                contentColor = if (taken) {
                                    PillboxColor.OnAccentContainer
                                } else {
                                    PillboxColor.Focus
                                },
                            )
                        },
                    )
                    Text(
                        text = reminderText(state.reminderTime),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 经期卡：最近一次出血记录或当前出血状态。 */
@Composable
private fun PeriodCard(summary: com.pillbox.core.model.period.PeriodTodaySummary) {
    val (chipText, chipContainer, chipContent, subtitle) = when (summary) {
        is com.pillbox.core.model.period.PeriodTodaySummary.NoRecord -> SummaryStyle(
            "无记录",
            PillboxColor.Background,
            PillboxColor.OnSurfaceVariant,
            "还没有记录",
        )

        is com.pillbox.core.model.period.PeriodTodaySummary.Bleeding -> SummaryStyle(
            "出血中",
            PillboxColor.PeriodContainer,
            PillboxColor.Period,
            "第 ${summary.dayIndex} 天",
        )

        is com.pillbox.core.model.period.PeriodTodaySummary.LastEnded -> SummaryStyle(
            "已结束",
            PillboxColor.Background,
            PillboxColor.OnSurfaceVariant,
            "距上次结束 ${summary.daysSinceEnd} 天",
        )
    }

    PillboxCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillboxHeader(
                title = "经期",
                subtitle = subtitle,
                trailing = {
                    PillboxStatusChip(
                        text = chipText,
                        containerColor = chipContainer,
                        contentColor = chipContent,
                    )
                },
            )
        }
    }
}

/** 专注卡：当日累计时长与运行中的会话。 */
@Composable
private fun FocusCard(summary: com.pillbox.core.model.focus.FocusTodaySummary) {
    val running = summary.running
    PillboxCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillboxHeader(
                title = "专注",
                subtitle = "今日累计 ${formatDuration(summary.totalSeconds)}",
                trailing = {
                    PillboxStatusChip(
                        text = if (running != null) "进行中" else "空闲",
                        containerColor = if (running != null) {
                            PillboxColor.FocusContainer
                        } else {
                            PillboxColor.Background
                        },
                        contentColor = if (running != null) {
                            PillboxColor.Focus
                        } else {
                            PillboxColor.OnSurfaceVariant
                        },
                    )
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "已完成 ${summary.sessionCount} 段会话",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
            // 跨午夜会话归属昨天，今日合计不含它；单独一行只读展示。
            summary.carryOver?.let { carryOver ->
                Text(
                    text = "上一段 ${formatDuration(carryOver.activeSeconds)} 已计入昨日",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceMuted,
                )
            }
        }
    }
}

/** 摘要样式组合。 */
private data class SummaryStyle(
    val chipText: String,
    val chipContainer: androidx.compose.ui.graphics.Color,
    val chipContent: androidx.compose.ui.graphics.Color,
    val subtitle: String,
)

private fun reminderText(time: java.time.LocalTime?): String =
    if (time == null) "未设置提醒时间" else "提醒时间 ${"%02d:%02d".format(time.hour, time.minute)}"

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
