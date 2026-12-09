package com.pillbox.feature.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.medbox.MedicationGuidance
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.medbox.PillboxThumbnailSlot
import com.pillbox.core.model.medbox.PillboxThumbnailState
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.today.MedicationOverview
import com.pillbox.core.model.today.TodayOverview
import com.pillbox.core.model.today.canStart
import java.time.LocalDate
import java.time.LocalTime

/**
 * 今日页。
 *
 * 今日页不拥有状态：每次渲染从三个模块读摘要，
 * 动作转给提供方模块（见 Issue #9）。
 *
 * 界面只负责渲染 [TodayOverview] 并把用户操作回调出去；
 * 「现在能不能标记 / 能不能撤销」这类规则在 `core:model` 里派生，
 * 可以用普通 JVM 测试覆盖。
 */
@Composable
fun TodayScreen(
    overview: TodayOverview,
    today: LocalDate,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
    onStartFocus: () -> Unit,
    onOpenMedbox: () -> Unit,
    onOpenPeriod: () -> Unit,
    onOpenSymptom: (LocalDate) -> Unit,
    onOpenFocus: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showQuickAdd by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillboxHeader(
            title = "今日",
            subtitle = formatToday(today),
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showQuickAdd = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "快速记录",
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "设置",
                        )
                    }
                }
            },
        )

        MedicationCard(
            overview = overview,
            onMarkTaken = onMarkTaken,
            onUndo = onUndo,
            onOpenMedbox = onOpenMedbox,
        )
        PeriodCard(
            summary = overview.period,
            onOpenPeriod = onOpenPeriod,
        )
        FocusCard(
            summary = overview.focus,
            week = overview.focusWeek,
            onStartFocus = onStartFocus,
            onOpenFocus = onOpenFocus,
        )
    }

    if (showQuickAdd) {
        QuickAddDialog(
            today = today,
            onDismiss = { showQuickAdd = false },
            onOpenMedbox = {
                showQuickAdd = false
                onOpenMedbox()
            },
            onOpenPeriod = {
                showQuickAdd = false
                onOpenPeriod()
            },
            onOpenSymptom = {
                showQuickAdd = false
                onOpenSymptom(today)
            },
        )
    }
}

/**
 * 快速记录入口。
 *
 * 补记服药、记录经期与症状快记都在各自模块里完成，
 * 这里只提供入口，不复制记录逻辑（约定 §3.1）。
 */
@Composable
private fun QuickAddDialog(
    today: LocalDate,
    onDismiss: () -> Unit,
    onOpenMedbox: () -> Unit,
    onOpenPeriod: () -> Unit,
    onOpenSymptom: (LocalDate) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("快速记录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "补记服药请在药盒中选择日期后记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                TextButton(onClick = onOpenMedbox) { Text("补记服药") }
                TextButton(onClick = onOpenPeriod) { Text("记录经期") }
                TextButton(onClick = { onOpenSymptom(today) }) { Text("记录症状") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 服药卡：今日药片、类型、提醒时间和记录状态。 */
@Composable
private fun MedicationCard(
    overview: TodayOverview,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
    onOpenMedbox: () -> Unit,
) {
    val medication = overview.medication
    PillboxCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (medication) {
                MedicationOverview.NotConfigured -> {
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
                    Button(onClick = onOpenMedbox) { Text("去设置药板") }
                }

                MedicationOverview.NoPlanToday -> {
                    PillboxHeader(
                        title = "服药",
                        subtitle = "今天没有计划",
                        trailing = {
                            PillboxStatusChip(
                                text = "无计划",
                                containerColor = PillboxColor.Background,
                                contentColor = PillboxColor.OnSurfaceVariant,
                            )
                        },
                    )
                    Text(
                        text = "当前药板没有覆盖今天，可以在药盒里确认下一板。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                    OutlinedButton(onClick = onOpenMedbox) { Text("去药盒") }
                }

                is MedicationOverview.Scheduled -> {
                    val taken = medication.takenAt != null
                    PillboxHeader(
                        title = "服药",
                        subtitle = "第 ${medication.pillIndex} 粒 · ${medication.pillKind.label}",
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
                        text = reminderText(medication.reminderTime),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                    if (taken) {
                        Text(
                            text = "已于 ${formatClock(medication.takenAt!!, medication.offsetMinutes)} 服用",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PillboxColor.OnSurface,
                        )
                    }

                    MedicationActions(
                        medication = medication,
                        onMarkTaken = onMarkTaken,
                        onUndo = onUndo,
                    )

                    // 漏服、补服或调整用药的入口一律引导查阅说明书或咨询药师。
                    Text(
                        text = MEDICATION_GUIDANCE,
                        style = MaterialTheme.typography.bodySmall,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }

            overview.thumbnail?.let { thumbnail ->
                HorizontalDivider(color = PillboxColor.Divider)
                PillboardThumbnail(
                    thumbnail = thumbnail,
                    onOpenMedbox = onOpenMedbox,
                )
            }
        }
    }
}

/** 打卡与撤销按钮；只读回看时给出说明而不是隐藏操作。 */
@Composable
private fun MedicationActions(
    medication: MedicationOverview.Scheduled,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
) {
    when {
        medication.canMark -> Button(onClick = onMarkTaken) { Text("标记已服用") }
        medication.canUndo -> OutlinedButton(onClick = onUndo) { Text("撤销记录") }
        else -> Text(
            text = "这一天的记录只能回看，不能再修改。",
            style = MaterialTheme.typography.bodyMedium,
            color = PillboxColor.OnSurfaceVariant,
        )
    }

    medication.backfillDate?.let { date ->
        Text(
            text = "$date 还没有记录，可以补记。",
            style = MaterialTheme.typography.bodySmall,
            color = PillboxColor.OnSurfaceVariant,
        )
    }
}

/**
 * 药板缩略图。
 *
 * 28 粒压缩成一行小格：已服用、未记录与未来计划用不同形状区分，
 * 颜色只作辅助识别；点击进入药盒。
 */
@Composable
private fun PillboardThumbnail(
    thumbnail: PillboxThumbnail,
    onOpenMedbox: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenMedbox)
            .semantics(mergeDescendants = true) {
                contentDescription = thumbnailDescription(thumbnail)
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "${thumbnail.startDate} 至 ${thumbnail.endDate} · 点按进入药盒",
            style = MaterialTheme.typography.labelMedium,
            color = PillboxColor.OnSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            thumbnail.slots.forEach { slot ->
                ThumbnailCell(
                    slot = slot,
                    isToday = slot.index == thumbnail.todayIndex,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ThumbnailLegend()
    }
}

/**
 * 缩略图的一格。
 *
 * 形状区分记录状态：实心圆点为已服用，空心圆点为未记录，
 * 方块为未来计划；类型由读屏描述给出。
 */
@Composable
private fun ThumbnailCell(
    slot: PillboxThumbnailSlot,
    isToday: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = if (slot.state == PillboxThumbnailState.PLANNED) {
        RoundedCornerShape(2.dp)
    } else {
        CircleShape
    }
    // 颜色只作辅助识别：形状与描边共同区分「已服用 / 未记录 / 计划中」。
    val background = when (slot.state) {
        PillboxThumbnailState.TAKEN -> PillboxColor.Accent
        PillboxThumbnailState.PLANNED -> PillboxColor.AccentContainer
        PillboxThumbnailState.NOT_RECORDED -> Color.Transparent
    }
    val border = when {
        isToday -> BorderStroke(2.dp, PillboxColor.Accent)
        slot.state == PillboxThumbnailState.TAKEN -> null
        else -> BorderStroke(1.dp, PillboxColor.OnSurfaceMuted)
    }

    Box(
        modifier = modifier
            .heightIn(min = 18.dp)
            // 整块缩略图由父级一次性朗读，逐格不再重复，避免一次读出 28 条描述。
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(shape)
                .background(background)
                .then(border?.let { Modifier.border(it, shape) } ?: Modifier),
        )
    }
}

/**
 * 缩略图的读屏描述。
 *
 * 整块缩略图一次性朗读：日期范围、药片类型构成与各状态的粒数；
 * 不逐格朗读，避免一次读出 28 条描述。
 */
private fun thumbnailDescription(thumbnail: PillboxThumbnail): String {
    val taken = thumbnail.slots.count { it.state == PillboxThumbnailState.TAKEN }
    val missing = thumbnail.slots.count { it.state == PillboxThumbnailState.NOT_RECORDED }
    val planned = thumbnail.slots.count { it.state == PillboxThumbnailState.PLANNED }
    return "药板缩略图，${thumbnail.startDate} 至 ${thumbnail.endDate}，" +
        "共 ${thumbnail.pillCount} 粒，活性片 ${thumbnail.activeCount} 粒、安慰剂 ${thumbnail.placeboCount} 粒；" +
        "已服用 $taken 粒，未记录 $missing 粒，计划中 $planned 粒；点按进入药盒"
}

/** 缩略图图例：形状说明，避免只靠颜色识别。 */
@Composable
private fun ThumbnailLegend() {
    Text(
        text = "实心圆点：已服用　空心圆点：未记录　方块：计划中　粗边框：今天",
        style = MaterialTheme.typography.bodySmall,
        color = PillboxColor.OnSurfaceVariant,
    )
}

/** 经期卡：最近一次记录或当前出血记录。 */
@Composable
private fun PeriodCard(
    summary: PeriodTodaySummary,
    onOpenPeriod: () -> Unit,
) {
    val (chipText, chipContainer, chipContent, subtitle) = when (summary) {
        is PeriodTodaySummary.NoRecord -> SummaryStyle(
            "无记录",
            PillboxColor.Background,
            PillboxColor.OnSurfaceVariant,
            "还没有记录",
        )

        is PeriodTodaySummary.Bleeding -> SummaryStyle(
            "出血中",
            PillboxColor.PeriodContainer,
            PillboxColor.Period,
            "第 ${summary.dayIndex} 天 · 自 ${summary.startedOn}",
        )

        is PeriodTodaySummary.LastEnded -> SummaryStyle(
            "已结束",
            PillboxColor.Background,
            PillboxColor.OnSurfaceVariant,
            "${summary.startDate} 至 ${summary.endDate} · 距上次结束 ${summary.daysSinceEnd} 天",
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
            OutlinedButton(onClick = onOpenPeriod) { Text("去经期页记录") }
        }
    }
}

/** 专注卡：当日累计时长与运行中的会话。 */
@Composable
private fun FocusCard(
    summary: FocusTodaySummary,
    week: FocusWeekSummary,
    onStartFocus: () -> Unit,
    onOpenFocus: () -> Unit,
) {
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
            Text(
                text = "已完成 ${summary.sessionCount} 段会话",
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
            // 本周合计与专注页读同一份记录；会话更正或删除后同步更新。
            Text(
                text = if (week.isEmpty) {
                    "本周还没有完成的专注记录"
                } else {
                    "本周累计 ${formatDuration(week.totalSeconds)} · ${week.sessionCount} 段"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
            // 跨午夜会话归属昨天，今日合计不含它；单独一行只读展示。
            summary.carryOver?.let { carryOver ->
                Text(
                    text = "上一段 ${formatDuration(carryOver.activeSeconds)} 已计入昨日",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceMuted,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (summary.canStart) {
                    Button(onClick = onStartFocus) { Text("开始专注") }
                }
                OutlinedButton(onClick = onOpenFocus) { Text("去专注页") }
            }
        }
    }
}

/** 摘要样式组合。 */
private data class SummaryStyle(
    val chipText: String,
    val chipContainer: Color,
    val chipContent: Color,
    val subtitle: String,
)

private fun reminderText(time: LocalTime?): String =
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

/**
 * 按保存的本地偏移格式化时点。
 *
 * 时区变化后仍显示当时的钟点，而不是换算后的时间（约定 §1.4）。
 */
internal fun formatClock(instant: java.time.Instant, offsetMinutes: Int): String {
    val time = java.time.OffsetDateTime.ofInstant(
        instant,
        java.time.ZoneOffset.ofTotalSeconds(offsetMinutes * 60),
    ).toLocalTime()
    // 只显示到分钟：提醒时间也是 HH:mm，不出现秒与毫秒。
    return "%02d:%02d".format(time.hour, time.minute)
}

/** 今天的日期文案。 */
internal fun formatToday(today: LocalDate): String =
    "${today.year} 年 ${today.monthValue} 月 ${today.dayOfMonth} 日"

/**
 * 漏服、补服或调整用药的引导文案。
 *
 * 与药盒页共用同一句提示（`core:model` 的 `MedicationGuidance`），
 * 避免两处措辞不一致。
 */
internal const val MEDICATION_GUIDANCE = MedicationGuidance.TEXT
