package com.pillbox.feature.period

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.label
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.period.SymptomDay
import java.time.LocalDate

/**
 * 本月已填写的快记。
 *
 * 用于回看历史，也可以点进去补记或修改那一天的记录。
 */
@Composable
fun SymptomHistory(
    days: List<SymptomDay>,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (days.isEmpty()) return

    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillboxSectionTitle("快记历史")

            days.forEach { day ->
                val isSelected = day.date == selected
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(selected = isSelected, role = Role.Button) { onSelect(day.date) }
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (isSelected) "${formatDay(day.date)} · 当前" else formatDay(day.date),
                        style = MaterialTheme.typography.titleSmall,
                        color = PillboxColor.OnSurface,
                    )
                    Text(
                        text = day.summary(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * 当天四项的简要描述。
 *
 * 未填写的项不出现，这样一眼能看出那天填了几项。
 */
private fun SymptomDay.summary(): String {
    val parts = SymptomField.entries.mapNotNull { field ->
        levelOf(field)?.let { "${field.label}：${it.label}" }
    }
    return parts.joinToString("　")
}
