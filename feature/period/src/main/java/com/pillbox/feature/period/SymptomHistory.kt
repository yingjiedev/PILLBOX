package com.pillbox.feature.period

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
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
            PillboxHeader(
                title = "快记历史",
                subtitle = "本月已填写 ${days.size} 天，点一下可以补记或修改",
            )

            days.forEach { day ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatDay(day.date),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurface,
                        modifier = Modifier.semantics {
                            contentDescription = "${day.date.year} 年 ${day.date.monthValue} 月 ${day.date.dayOfMonth} 日"
                        },
                    )
                    Text(
                        text = day.summary(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f),
                    )
                    TextButton(onClick = { onSelect(day.date) }) {
                        Text(if (day.date == selected) "当前" else "查看")
                    }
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
