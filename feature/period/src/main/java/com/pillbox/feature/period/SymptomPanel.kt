package com.pillbox.feature.period

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Healing
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.YearMonthPickerDialog
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.label
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.contract.levels
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SymptomDay
import java.time.LocalDate
import java.time.YearMonth

/** 只读写所选日期。四项分别保存，未填与主动选择「无痛经」分开显示。 */
@Composable
fun SymptomPanel(
    date: LocalDate,
    today: LocalDate,
    onSelectMonth: (YearMonth) -> Unit,
    symptom: SymptomDay?,
    onSelect: (SymptomField, SymptomLevel?) -> Unit,
    modifier: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
) {
    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(headerModifier) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (date == today) "今日状态快记" else "状态快记",
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    SymptomMonthButton(YearMonth.from(date), onSelectMonth)
                }
                Text(
                    text = formatFullDay(date),
                    style = MaterialTheme.typography.titleMedium,
                    color = PillboxColor.PeriodOnContainer,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Text(
                    text = if (date > today) "${formatDay(date)}还没到，未来日期不能提前填写快记。"
                    else "点选保存，再点清除",
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceMuted,
                )
            }
            if (date > today) return@Column

            HorizontalDivider(color = PillboxColor.Divider)
            SymptomField.entries.forEach { field ->
                SymptomFieldRow(field, symptom?.levelOf(field)) { onSelect(field, it) }
            }
        }
    }
}

@Composable
private fun SymptomMonthButton(month: YearMonth, onSelect: (YearMonth) -> Unit) {
    var open by rememberSaveable(month) { mutableStateOf(false) }
    TextButton(
        onClick = { open = true },
        modifier = Modifier.heightIn(min = 48.dp).semantics {
            contentDescription = "选择快记年月，${month.year} 年 ${month.monthValue} 月"
        },
    ) {
        Icon(Icons.Outlined.DateRange, contentDescription = null, Modifier.size(18.dp))
        Text("切换年月", Modifier.padding(start = 4.dp))
    }
    if (open) {
        YearMonthPickerDialog(
            value = month,
            onDismiss = { open = false },
            onConfirm = {
                open = false
                onSelect(it)
            },
        )
    }
}

@Composable
private fun SymptomFieldRow(
    field: SymptomField,
    current: SymptomLevel?,
    onSelect: (SymptomLevel?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                    contentDescription = "${field.label}当前取值：${current?.label ?: "未填写"}"
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val icon = when (field) {
                    SymptomField.PAIN -> Icons.Outlined.Healing
                    SymptomField.MOOD -> Icons.Outlined.Mood
                    SymptomField.ENERGY -> Icons.Outlined.Bolt
                    SymptomField.SLEEP -> Icons.Outlined.NightsStay
                }
                Icon(icon, contentDescription = null, Modifier.size(22.dp), tint = PillboxColor.Period)
                Text(field.label, style = MaterialTheme.typography.titleMedium)
            }
            if (current == null) {
                Text(
                    "未填写",
                    modifier = Modifier.padding(end = 8.dp).clearAndSetSemantics {},
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceMuted,
                )
            } else {
                TextButton(onClick = { onSelect(null) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("清除${field.label}", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        SymptomOptions(field, current, onSelect)
    }
}

@Composable
private fun SymptomOptions(
    field: SymptomField,
    current: SymptomLevel?,
    onSelect: (SymptomLevel?) -> Unit,
) {
    val levels = field.levels()
    val labels = levels.map { level ->
        when (level) {
            is SymptomLevel.Pain -> if (level.level == PainLevel.NONE) level.label else level.label.removeSuffix("痛经")
            is SymptomLevel.Energy -> level.label.removePrefix("精力")
            else -> level.label
        }
    }
    val fontSize = MaterialTheme.typography.labelLarge.fontSize
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        // 每列留出最长中文选项和内边距。四档放不下时排成两行，避免单项落单。
        val gap = 8.dp
        val minCell = with(LocalDensity.current) {
            maxOf(48.dp, fontSize.toDp() * labels.maxOf { it.length } + 12.dp)
        }
        val columns = when {
            maxWidth >= minCell * levels.size + gap * (levels.size - 1) -> levels.size
            levels.size == 4 && maxWidth >= minCell * 2 + gap -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            levels.indices.chunked(columns).forEach { indices ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    indices.forEach { index ->
                        val level = levels[index]
                        val selected = level == current
                        SymptomChoice(
                            label = labels[index],
                            description = "${field.label}，${level.label}",
                            selected = selected,
                            onClick = { onSelect(if (selected) null else level) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SymptomChoice(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics {
            role = Role.RadioButton
            contentDescription = description
        },
        shape = MaterialTheme.shapes.small,
        color = if (selected) PillboxColor.PeriodContainer else PillboxColor.Background,
        contentColor = if (selected) PillboxColor.PeriodOnContainer else PillboxColor.OnSurface,
        border = if (selected) BorderStroke(2.dp, PillboxColor.Period)
        else BorderStroke(1.dp, PillboxColor.Divider),
    ) {
        Box(Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}
