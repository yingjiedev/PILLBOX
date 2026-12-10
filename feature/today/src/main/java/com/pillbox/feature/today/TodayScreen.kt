package com.pillbox.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeroCard
import com.pillbox.core.designsystem.component.PillboxIllustration
import com.pillbox.core.designsystem.component.PillboxMedicationButton
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.component.PillboxStatTile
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
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PillboxPageHeader(
            title = "Hi，然然",
            subtitle = "今天第 14 天 · 卵泡期",
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "设置",
                            tint = PillboxColor.OnSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    IconButton(onClick = { showQuickAdd = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "快速记录",
                            tint = PillboxColor.OnSurface,
                            modifier = Modifier.size(26.dp),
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PeriodTile(
                summary = overview.period,
                onOpenPeriod = onOpenPeriod,
                modifier = Modifier.weight(1f),
            )
            FocusTile(
                summary = overview.focus,
                week = overview.focusWeek,
                onStartFocus = onStartFocus,
                onOpenFocus = onOpenFocus,
                modifier = Modifier.weight(1f),
            )
        }

        overview.thumbnail?.let { thumbnail ->
            PillBoardCard(thumbnail = thumbnail, onOpenMedbox = onOpenMedbox)
        }

        InsightCard()

        Spacer(Modifier.height(8.dp))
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

/** 服药 Hero 卡：今日药片、类型、提醒时间和记录状态。 */
@Composable
private fun MedicationCard(
    overview: TodayOverview,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
    onOpenMedbox: () -> Unit,
) {
    val medication = overview.medication
    PillboxHeroCard {
        when (medication) {
            MedicationOverview.NotConfigured -> {
                Text(
                    text = "今日服药 · 优思悦",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                Text(
                    text = "还没有设置药板",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PillboxColor.OnSurface,
                )
                Text(
                    text = "设置药板后，这里会显示今天的药片与提醒时间。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                HeroButton(text = "去设置药板", onClick = onOpenMedbox)
            }

            MedicationOverview.NoPlanToday -> {
                Text(
                    text = "今日服药 · 优思悦",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                Text(
                    text = "今天没有计划",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PillboxColor.OnSurface,
                )
                Text(
                    text = "当前药板没有覆盖今天，可以在药盒里确认下一板。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                HeroButton(text = "去药盒", onClick = onOpenMedbox)
            }

            is MedicationOverview.Scheduled -> {
                val taken = medication.takenAt != null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "今日服药 · 优思悦",
                                style = MaterialTheme.typography.bodyMedium,
                                color = PillboxColor.OnSurfaceVariant,
                            )
                            PillboxStatusChip(
                                text = if (taken) "已服用" else "未记录",
                                containerColor = if (taken) {
                                    PillboxColor.Accent.copy(alpha = 0.18f)
                                } else {
                                    Color.White.copy(alpha = 0.7f)
                                },
                                contentColor = if (taken) {
                                    PillboxColor.OnAccentContainer
                                } else {
                                    PillboxColor.OnSurfaceVariant
                                },
                            )
                        }
                        Text(
                            text = "第 ${medication.pillIndex} 粒",
                            style = MaterialTheme.typography.displayMedium,
                            color = PillboxColor.OnSurface,
                        )
                        Text(
                            text = "${medication.pillKind.label} · ${reminderText(medication.reminderTime)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PillboxColor.OnSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier.width(104.dp),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        PillboxIllustration(modifier = Modifier.size(112.dp))
                    }
                }

                if (taken) {
                    Text(
                        text = "已于 ${formatClock(medication.takenAt!!, medication.offsetMinutes)} 服用",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }

                MedicationActions(
                    medication = medication,
                    onMarkTaken = onMarkTaken,
                    onUndo = onUndo,
                )

                medication.backfillDate?.let { date ->
                    Text(
                        text = "$date 还没有记录，可以补记。",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }

                // 漏服、补服或调整用药的入口一律引导查阅说明书或咨询药师。
                Text(
                    text = MEDICATION_GUIDANCE,
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceMuted,
                )
            }
        }
    }
}

/** Hero 卡上的浅色按钮。 */
@Composable
private fun HeroButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.72f))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = PillboxColor.OnAccentContainer,
        )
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
        medication.canMark -> PillboxMedicationButton(
            text = "标记已服用",
            onClick = onMarkTaken,
        )
        medication.canUndo -> PillboxMedicationButton(
            text = "已服用 ✓",
            onClick = onUndo,
            taken = true,
        )
        else -> Text(
            text = "这一天的记录只能回看，不能再修改。",
            style = MaterialTheme.typography.bodySmall,
            color = PillboxColor.OnSurfaceVariant,
        )
    }

    if (medication.canUndo) {
        TextButton(onClick = onUndo, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "撤销记录",
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnAccentContainer,
            )
        }
    }
}

/** 经期瓦片：当前出血状态或最近一次记录。 */
@Composable
private fun PeriodTile(
    summary: PeriodTodaySummary,
    onOpenPeriod: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (value, footnote) = when (summary) {
        is PeriodTodaySummary.NoRecord -> "无记录" to "还没有记录"
        is PeriodTodaySummary.Bleeding -> "第 ${summary.dayIndex} 天" to "自 ${summary.startedOn}"
        is PeriodTodaySummary.LastEnded ->
            "已结束" to "${summary.startDate} 至 ${summary.endDate}"
    }
    PillboxStatTile(
        label = "经期",
        value = value,
        footnote = footnote,
        modifier = modifier.clickable(onClick = onOpenPeriod),
        dotColor = PillboxColor.PeriodContainer,
    )
}

/** 专注瓦片：当日累计、会话数与本周合计。 */
@Composable
private fun FocusTile(
    summary: FocusTodaySummary,
    week: FocusWeekSummary,
    onStartFocus: () -> Unit,
    onOpenFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val running = summary.running
    PillboxCard(modifier = modifier.clickable(onClick = onOpenFocus), elevation = 8.dp) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "今日专注",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (running != null) {
                    PillboxStatusChip(
                        text = if (running.state == com.pillbox.core.model.focus.RunningState.PAUSED) {
                            "已暂停"
                        } else {
                            "进行中"
                        },
                        containerColor = PillboxColor.FocusContainer,
                        contentColor = PillboxColor.Focus,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(PillboxColor.FocusContainer),
                    )
                }
            }
            Text(
                text = formatDuration(summary.totalSeconds),
                style = MaterialTheme.typography.headlineMedium,
                color = PillboxColor.OnSurface,
            )
            Text(
                text = "已完成 ${summary.sessionCount} 段会话",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceVariant,
            )
            // 本周合计与专注页读同一份记录；会话更正或删除后同步更新。
            Text(
                text = if (week.isEmpty) {
                    "本周还没有完成的专注记录"
                } else {
                    "本周累计 ${formatDuration(week.totalSeconds)} · ${week.sessionCount} 段"
                },
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
            )
            // 跨午夜会话归属昨天，今日合计不含它；单独一行只读展示。
            summary.carryOver?.let { carryOver ->
                Text(
                    text = "上一段 ${formatDuration(carryOver.activeSeconds)} 已计入昨日",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceMuted,
                )
            }
            if (summary.canStart) {
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .background(PillboxColor.FocusContainer)
                        .clickable(onClick = onStartFocus)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "开始专注",
                        style = MaterialTheme.typography.labelLarge,
                        color = PillboxColor.Focus,
                    )
                }
            }
        }
    }
}

/** 药板卡：28 粒点阵与图例，点按进入药盒。 */
@Composable
private fun PillBoardCard(
    thumbnail: PillboxThumbnail,
    onOpenMedbox: () -> Unit,
) {
    PillboxCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenMedbox)
                .semantics(mergeDescendants = true) {
                    contentDescription = thumbnailDescription(thumbnail)
                }
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "优思悦 28 粒药盒",
                    style = MaterialTheme.typography.titleMedium,
                    color = PillboxColor.OnSurface,
                )
                Text(
                    text = "当前药板",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }

            ThumbnailGrid(thumbnail = thumbnail)

            Text(
                text = "${thumbnail.startDate} 至 ${thumbnail.endDate} · 点按进入药盒",
                style = MaterialTheme.typography.labelMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
            ThumbnailLegend()
        }
    }
}

/** 28 粒点阵：每行 9 粒，形状区分记录状态。 */
@Composable
private fun ThumbnailGrid(thumbnail: PillboxThumbnail) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        thumbnail.slots.chunked(COLUMNS).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { slot ->
                    ThumbnailCell(
                        slot = slot,
                        isToday = slot.index == thumbnail.todayIndex,
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(COLUMNS - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * 点阵的一格。
 *
 * 形状区分记录状态：已服用为填色圆点带勾，未记录为空心圆，
 * 计划中为浅色填空圆；今天加一圈外环。类型由读屏描述给出。
 */
@Composable
private fun ThumbnailCell(
    slot: PillboxThumbnailSlot,
    isToday: Boolean,
    modifier: Modifier = Modifier,
) {
    val background = when (slot.state) {
        PillboxThumbnailState.TAKEN -> PillboxColor.Accent
        PillboxThumbnailState.PLANNED -> PillboxColor.AccentContainer
        PillboxThumbnailState.NOT_RECORDED -> Color.Transparent
    }
    val border = when {
        isToday -> androidx.compose.foundation.BorderStroke(2.dp, PillboxColor.Accent)
        slot.state == PillboxThumbnailState.NOT_RECORDED ->
            androidx.compose.foundation.BorderStroke(1.dp, PillboxColor.OnSurfaceMuted.copy(alpha = 0.5f))
        else -> null
    }

    Box(
        modifier = modifier
            .heightIn(min = 30.dp)
            // 整块缩略图由父级一次性朗读，逐格不再重复，避免一次读出 28 条描述。
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(background)
                .then(border?.let { Modifier.border(it, CircleShape) } ?: Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (slot.state == PillboxThumbnailState.TAKEN) {
                Text(
                    text = "✓",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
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
        color = PillboxColor.OnSurfaceMuted,
    )
}

/** 洞察卡：沿用设计稿的占位文案，尚未接入推断能力。 */
@Composable
private fun InsightCard() {
    PillboxCard {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(PillboxColor.TileSand),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "💡", style = MaterialTheme.typography.titleMedium)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "温暖的智能洞察",
                    style = MaterialTheme.typography.labelMedium,
                    color = PillboxColor.OnSurfaceMuted,
                )
                Text(
                    text = "今天状态很棒，适合在 14:00 开启一段深度专注 ✨",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurface,
                )
            }
        }
    }
}

private fun reminderText(time: LocalTime?): String =
    if (time == null) "未设置提醒" else "${"%02d:%02d".format(time.hour, time.minute)} 提醒"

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

private const val COLUMNS = 9
