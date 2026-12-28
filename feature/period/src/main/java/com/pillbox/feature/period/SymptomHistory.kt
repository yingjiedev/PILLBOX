package com.pillbox.feature.period

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.label
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.period.PeriodMonthReview
import com.pillbox.core.model.period.SymptomDay
import java.time.LocalDate
import java.time.YearMonth

private data class SymptomFilter(val field: SymptomField, val level: SymptomLevel)

/** 筛选只改变当月的列表，点日期才会改变日历与原始四项面板。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SymptomHistory(
    review: PeriodMonthReview,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
) {
    val month = YearMonth.from(selected)
    var filter by remember(month) { mutableStateOf<SymptomFilter?>(null) }
    var choosing by remember(month) { mutableStateOf(false) }
    var expanded by remember(month, filter) { mutableStateOf(false) }
    val days = filter?.let { review.matchingSymptomDays(it.field, it.level) } ?: review.symptomDays
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PillboxSectionTitle("快记历史", modifier = Modifier.weight(1f))
        TextButton(onClick = { choosing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("筛选")
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
    }
    filter?.let { choice ->
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "${choice.field.label} · ${choice.level.label} · ${days.size} 天",
                modifier = Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleSmall,
            )
            TextButton(onClick = { filter = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("清除筛选")
            }
        }
    }
    if (days.isEmpty()) {
        Text("本月没有符合筛选条件的快记。", color = PillboxColor.OnSurfaceVariant)
    }
    val latest = days.asReversed()
    val collapsible = filter == null && latest.size > PreviewDays
    val visible = if (collapsible && !expanded) latest.take(PreviewDays) else latest
    visible.forEach { day ->
        val isSelected = day.date == selected
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(selected = isSelected, role = Role.Button) { onSelect(day.date) }
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (isSelected) "${formatDay(day.date)} · 当前" else formatDay(day.date),
                style = MaterialTheme.typography.titleSmall,
                color = PillboxColor.OnSurface,
            )
            Text(day.summary(), style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        }
    }
    if (collapsible) {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (expanded) "收起" else "展开全部 ${latest.size} 天")
        }
    }
    if (choosing) {
        SymptomFilterDialog(review, filter, onDismiss = { choosing = false }) {
            filter = it
            choosing = false
        }
    }
}

private const val PreviewDays = 3

@Composable
private fun SymptomFilterDialog(
    review: PeriodMonthReview,
    filter: SymptomFilter?,
    onDismiss: () -> Unit,
    onChoose: (SymptomFilter) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PillboxColor.Surface,
        title = { Text("筛选本月快记", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                review.symptomBreakdown.forEach { breakdown ->
                    val field = breakdown.field
                    PillboxSectionTitle("${field.label} · 已填 ${breakdown.filledDays} 天", Modifier.padding(vertical = 8.dp))
                    breakdown.daysByLevel.entries.sortedByDescending { it.value }.forEach { (level, count) ->
                        val option = SymptomFilter(field, level)
                        val active = option == filter
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(if (active) PillboxColor.AccentContainer else Color.Transparent)
                                .selectable(active, role = Role.RadioButton) { onChoose(option) }
                                .semantics { contentDescription = "${field.label}，${level.label}，$count 天" }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                "${level.label} · $count 天",
                                Modifier.weight(1f),
                                color = if (count == 0) PillboxColor.OnSurfaceMuted else PillboxColor.OnSurface,
                                style = if (count == 0) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                            )
                            if (active) Icon(Icons.Default.Check, null, tint = PillboxColor.OnAccentContainer)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("关闭") }
        },
    )
}

/**
 * 当天四项的简要描述。
 *
 * 未填写的项不出现，这样一眼能看出那天填了几项。
 */
internal fun SymptomDay.summary(): String {
    val parts = SymptomField.entries.mapNotNull { field ->
        levelOf(field)?.let { "${field.label}：${it.label}" }
    }
    return parts.joinToString("　")
}
