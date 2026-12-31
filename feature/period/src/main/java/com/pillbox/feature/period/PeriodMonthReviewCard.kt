package com.pillbox.feature.period

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.period.PeriodMonthReview
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PeriodMonthReviewCard(
    month: YearMonth,
    review: PeriodMonthReview,
    selected: LocalDate,
    onViewBleeding: (LocalDate) -> Unit,
    onViewSymptom: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    headingModifier: Modifier = Modifier,
) {
    val latestBleedingDate = review.bleedingByDate.keys.maxOrNull()
    val latestSymptomDate = review.symptomDays.lastOrNull()?.date

    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = headingModifier.semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PillboxSectionTitle("${month.year} 年 ${month.monthValue} 月回顾")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.WaterDrop, null, Modifier.size(20.dp), tint = PillboxColor.Period)
                        Text("实际出血 ${review.bleedingByDate.size} 天", style = MaterialTheme.typography.titleMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(20.dp), tint = PillboxColor.Focus)
                        Text("有快记 ${review.symptomDays.size} 天", style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (latestBleedingDate == null && latestSymptomDate == null) {
                    Text(
                        text = "本月没有出血或快记记录。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
            latestBleedingDate?.let { date ->
                TextButton(onClick = { onViewBleeding(date) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("查看 ${formatDay(date)}的出血记录")
                }
            }
            latestSymptomDate?.let { date ->
                TextButton(onClick = { onViewSymptom(date) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("查看 ${formatDay(date)}的快记")
                }
                HorizontalDivider(color = PillboxColor.Divider)
                SymptomHistory(review, selected, onViewSymptom)
            }
            if (latestSymptomDate == null && latestBleedingDate != null) {
                Text("本月还没有快记。", color = PillboxColor.OnSurfaceVariant)
            }
        }
    }
}
