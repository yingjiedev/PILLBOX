package com.pillbox.feature.period

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

@Composable
internal fun PeriodMonthReviewCard(
    month: YearMonth,
    review: PeriodMonthReview,
    onViewBleeding: (LocalDate) -> Unit,
    onViewSymptom: (LocalDate) -> Unit,
) {
    val latestBleedingDate = review.bleedingByDate.keys.maxOrNull()
    val latestSymptomDate = review.symptomDays.lastOrNull()?.date

    PillboxCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PillboxSectionTitle("${month.year} 年 ${month.monthValue} 月回顾")
                Text(
                    text = "实际出血 ${review.bleedingByDate.size} 天",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurface,
                )
                Text(
                    text = "有快记 ${review.symptomDays.size} 天",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurface,
                )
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
            }
        }
    }
}
