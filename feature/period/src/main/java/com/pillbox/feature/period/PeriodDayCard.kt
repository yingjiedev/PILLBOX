package com.pillbox.feature.period

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.label
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.SymptomDay
import java.time.LocalDate

/** 一个日期只有一份状态快记，即使当天同时属于多段出血也不重复显示。 */
@Composable
internal fun PeriodDayCard(
    date: LocalDate,
    today: LocalDate,
    periods: List<BleedingPeriod>,
    symptom: SymptomDay?,
    message: String?,
    onEdit: (BleedingPeriod) -> Unit,
    onEnd: (BleedingPeriod) -> Unit,
    onStart: () -> Unit,
    onSymptoms: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    val readOnly = date > today
    val addInHeader = periods.size == 1 && date.year == today.year && LocalDensity.current.fontScale <= 1.15f
    val dateLabel = if (date.year == today.year) formatDay(date) else formatFullDay(date)
    Column(
        modifier.fillMaxWidth().background(Color.White.copy(alpha = .64f), shape)
            .border(1.dp, Color.White, shape).padding(horizontal = 16.dp).padding(bottom = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${dateLabel.replace(" ", "")} ${weekdayName(date)}",
                Modifier.weight(1f).semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
                style = MaterialTheme.typography.bodyLarge,
                color = PillboxColor.JournalInk,
            )
            if (!readOnly && periods.size == 1) {
                if (addInHeader && !periods.single().isOngoing) {
                    AddIntervalButton(onStart)
                }
                EditButton { onEdit(periods.single()) }
            }
        }
        if (message != null) {
            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                color = MaterialTheme.colorScheme.error)
        }
        if (periods.isEmpty()) {
            if (readOnly) {
                Text("未来日期还没有出血记录，也不能提前记录。", color = PillboxColor.OnSurfaceVariant)
            } else {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("该日没有出血记录。", style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant)
                    TextButton(
                        onClick = onStart,
                        modifier = Modifier.heightIn(min = 48.dp).semantics {
                            onClick(label = "开始于 ${formatFullDay(date)}", action = null)
                        },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("记录开始日", color = PillboxColor.JournalRose)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = PillboxColor.JournalRose)
                    }
                }
            }
        } else {
            periods.forEachIndexed { index, interval ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = PillboxColor.Divider)
                IntervalRow(
                    interval = interval, date = date, today = today,
                    editInline = periods.size > 1,
                    onEdit = { onEdit(interval) },
                    onEnd = { onEnd(interval) },
                )
            }
            if (readOnly) {
                Text("未来日期的已有记录仅供查看。")
            } else if (!addInHeader && periods.none { it.isOngoing }) {
                AddIntervalButton(onStart)
            }
        }
        if (!readOnly) {
            HorizontalDivider(Modifier.padding(top = 8.dp), color = PillboxColor.JournalAction.copy(alpha = .25f))
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (date == today) "今日状态" else "当天状态", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                Box(
                    Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onSymptoms),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "记症状",
                        Modifier.background(PillboxColor.JournalRose, RoundedCornerShape(8.dp))
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                    )
                }
            }
            SymptomSummary(symptom)
        }
    }
}

@Composable
private fun AddIntervalButton(onStart: () -> Unit) {
    TextButton(
        onClick = onStart,
        modifier = Modifier.heightIn(min = 48.dp).semantics {
            onClick(label = "在此日再记一段出血", action = null)
        },
    ) { Text("再记一段") }
}

@Composable
private fun EditButton(onEdit: () -> Unit) {
    IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Outlined.Edit, "编辑出血记录", Modifier.size(21.dp), tint = PillboxColor.OnSurfaceVariant)
    }
}

@Composable
private fun IntervalRow(
    interval: BleedingPeriod,
    date: LocalDate,
    today: LocalDate,
    editInline: Boolean,
    onEdit: () -> Unit,
    onEnd: () -> Unit,
) {
    fun day(value: LocalDate) = if (value.year == today.year) formatDay(value) else formatFullDay(value)
    val end = interval.endDate
    val label = if (end == null) {
        "${day(interval.startDate).replace(" ", "")}开始"
    } else {
        val days = end.toEpochDay() - interval.startDate.toEpochDay() + 1
        "${day(interval.startDate)} – ${day(end)} · 共 $days 天"
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text("出血第 ${date.toEpochDay() - interval.startDate.toEpochDay() + 1} 天",
                style = MaterialTheme.typography.headlineMedium, color = PillboxColor.OnSurface)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.JournalInk)
        }
        if (date <= today) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (end == null) {
                    TextButton(
                        onClick = onEnd,
                        modifier = Modifier.heightIn(min = 48.dp).semantics {
                            onClick(label = "结束于 ${formatFullDay(date)}", action = null)
                        },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("记录结束日", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.JournalRose)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                            Modifier.size(20.dp), tint = PillboxColor.JournalRose)
                    }
                }
                if (editInline) EditButton(onEdit)
            }
        }
    }
}

@Composable
private fun SymptomSummary(symptom: SymptomDay?) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        // 以最长的“未填写”预留等宽列，切换日期不会因内容长短而换行。
        val width = with(LocalDensity.current) { 16.sp.toDp() * 3 + 12.dp }
        val columns = if (maxWidth >= width * 4) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SymptomField.entries.chunked(columns).forEach { fields ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    fields.forEachIndexed { index, field ->
                        if (index > 0) VerticalDivider(Modifier.height(32.dp), color = PillboxColor.Divider)
                        val value = symptom?.levelOf(field)?.shortLabel()
                        Column(
                            Modifier.weight(1f).clearAndSetSemantics {
                                contentDescription = "${field.label}，" + (value?.let { "已记为$it" } ?: "未填写")
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(field.label, style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceVariant)
                            Text(value ?: "未填写", style = MaterialTheme.typography.bodyLarge,
                                fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold,
                                color = PillboxColor.OnSurface)
                        }
                    }
                }
            }
        }
    }
}
