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
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.PeriodMonthReview
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PeriodMonthReviewCard(
    month: YearMonth,
    review: PeriodMonthReview,
    amounts: Map<LocalDate, BleedingAmount>,
    selected: LocalDate,
    onViewBleeding: (LocalDate) -> Unit,
    onViewSymptom: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    headingModifier: Modifier = Modifier,
) {
    val latestBleedingDate = review.bleedingByDate.keys.maxOrNull()
    val recordedDates = review.recordedDates
    val latestSymptomDate = recordedDates.maxOrNull()
    val amountDays = remember(amounts, month) {
        amounts.entries.filter { YearMonth.from(it.key) == month }.sortedByDescending { it.key }
    }
    var showAllAmounts by remember(month) { mutableStateOf(false) }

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
                        Text("有快记 ${recordedDates.size} 天", style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (latestBleedingDate == null && latestSymptomDate == null && amountDays.isEmpty()) {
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
            // 按日期展示，保留在区间外的量值不计入实际出血天数。
            if (amountDays.isNotEmpty()) {
                Column {
                    val visible = if (showAllAmounts) amountDays else amountDays.take(3)
                    visible.forEach { (date, amount) ->
                        TextButton(
                            onClick = { onViewBleeding(date) },
                            modifier = Modifier.testTag("amount-review-$date").heightIn(min = 48.dp),
                        ) { Text("${formatDay(date)} · 出血量${amount.label}") }
                    }
                    if (amountDays.size > 3) {
                        TextButton(
                            onClick = { showAllAmounts = !showAllAmounts },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(if (showAllAmounts) "收起出血量" else "展开全部 ${amountDays.size} 天的出血量")
                        }
                    }
                }
            }
            latestSymptomDate?.let { date ->
                TextButton(onClick = { onViewSymptom(date) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("查看 ${formatDay(date)}的快记")
                }
                if (review.commonSymptoms.isNotEmpty()) {
                    HorizontalDivider(color = PillboxColor.Divider)
                    CommonSymptomHistory(month, review, onViewSymptom)
                }
                if (review.symptomDays.isNotEmpty()) {
                    HorizontalDivider(color = PillboxColor.Divider)
                    SymptomHistory(review, selected, onViewSymptom)
                }
            }
            if (latestSymptomDate == null && latestBleedingDate != null) {
                Text("本月还没有快记。", color = PillboxColor.OnSurfaceVariant)
            }
        }
    }
}

/** 历史按当时勾选的日期筛选，不受当前快捷项可见性影响。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommonSymptomHistory(month: YearMonth, review: PeriodMonthReview, onView: (LocalDate) -> Unit) {
    val datesBySymptom = remember(review.commonSymptoms) {
        CommonSymptom.entries.associateWith(review::matchingDates).filterValues { it.isNotEmpty() }
    }
    var filter by remember(month) { mutableStateOf<CommonSymptom?>(null) }
    Text("常用症状", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        datesBySymptom.forEach { (symptom, dates) ->
            FilterChip(
                selected = filter == symptom,
                onClick = { filter = if (filter == symptom) null else symptom },
                label = { Text("${symptom.label} · ${dates.size} 天") },
                modifier = Modifier.testTag("common-filter-${symptom.name}").heightIn(min = 48.dp),
            )
        }
    }
    filter?.let { selected ->
        datesBySymptom[selected].orEmpty().forEach { date ->
            val labels = review.commonSymptoms.getValue(date).sortedBy { it.ordinal }.joinToString("、") { it.label }
            TextButton(
                onClick = { onView(date) },
                modifier = Modifier.testTag("common-day-$date").heightIn(min = 48.dp),
            ) { Text("${formatDay(date)} · $labels") }
        }
    }
}
