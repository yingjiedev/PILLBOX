package com.pillbox.feature.period

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.period.DateRange
import com.pillbox.core.model.period.EstimateBasis
import com.pillbox.core.model.period.EstimateCondition
import com.pillbox.core.model.period.PeriodEstimate
import com.pillbox.core.model.period.PeriodEstimate.ShortageReason
import java.time.LocalDate

/**
 * 下次出血的估算卡片。
 *
 * 估算与实际记录分开表达：
 * - 卡片标题写明「估算」，读屏用户不会把它当成已记录的事实。
 * - 正文说明参考了哪些历史记录、周期长度是多少、估算有多不确定。
 * - 服药期间以实际记录为主，估算只作参考。
 *
 * 估算只基于用户自己的出血记录，不推断排卵期或生育窗口。
 *
 * @param estimate 估算结果。
 */
@Composable
fun PeriodEstimateCard(
    estimate: PeriodEstimate,
    modifier: Modifier = Modifier,
) {
    PillboxCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillboxHeader(
                title = "下次出血估算",
                subtitle = "根据你自己的出血记录推算，仅供参考",
                trailing = {
                    PillboxStatusChip(
                        text = "估算",
                        containerColor = PillboxColor.PeriodContainer,
                        contentColor = PillboxColor.PeriodOnContainer,
                    )
                },
            )

            when (estimate.condition) {
                EstimateCondition.SUFFICIENT -> SufficientEstimateBody(estimate)
                EstimateCondition.HIGHLY_VARIABLE -> VariableEstimateBody(estimate)
                EstimateCondition.INSUFFICIENT_HISTORY -> InsufficientEstimateBody(estimate)
                EstimateCondition.ON_MEDICATION -> MedicationEstimateBody(estimate)
            }
        }
    }
}

/** 记录足够且周期稳定：给出范围、依据与不确定性。 */
@Composable
private fun SufficientEstimateBody(estimate: PeriodEstimate) {
    val range = estimate.range ?: return
    val basis = estimate.basis ?: return

    Text(
        text = "预计下次出血：" + formatRange(range.start, range.end),
        style = MaterialTheme.typography.titleMedium,
        color = PillboxColor.OnSurface,
        modifier = Modifier.semantics { contentDescription = rangeDescription(range) },
    )
    BasisText(basis)
    Text(
        text = "估算区间 " + range.days + " 天，实际开始时间可能提前或延后。",
        style = MaterialTheme.typography.bodySmall,
        color = PillboxColor.OnSurfaceVariant,
    )
}

/** 记录变化较大：范围更宽，并明确说明不确定性更高。 */
@Composable
private fun VariableEstimateBody(estimate: PeriodEstimate) {
    val range = estimate.range ?: return
    val basis = estimate.basis ?: return

    Text(
        text = "预计下次出血：" + formatRange(range.start, range.end),
        style = MaterialTheme.typography.titleMedium,
        color = PillboxColor.OnSurface,
        modifier = Modifier.semantics {
            contentDescription = rangeDescription(range) + "，周期变化较大"
        },
    )
    BasisText(basis)
    Text(
        text = "周期长度在 " + basis.shortestCycle + "–" + basis.longestCycle + " 天之间变化，" +
            "估算区间 " + range.days + " 天，只能作粗略参考。",
        style = MaterialTheme.typography.bodySmall,
        color = PillboxColor.OnSurfaceVariant,
    )
}

/** 历史不足：说明还差什么，不给范围。 */
@Composable
private fun InsufficientEstimateBody(estimate: PeriodEstimate) {
    val tooOld = estimate.shortageReason == ShortageReason.RECORD_TOO_OLD
    Text(
        text = if (tooOld) "最近一次记录距今太久，暂不估算。" else "记录不足，暂不估算。",
        style = MaterialTheme.typography.titleMedium,
        color = PillboxColor.OnSurface,
        modifier = Modifier.semantics {
            contentDescription = if (tooOld) {
                "暂不提供估算：最近一次记录距今太久"
            } else {
                "暂不提供估算：记录不足"
            }
        },
    )
    Text(
        text = if (tooOld) {
            "补录或更新最近的出血记录后会重新计算。"
        } else {
            "需要至少 " + estimate.requiredSamples + " 次完整周期记录，现在有 " +
                estimate.sampleCount + " 次。继续记录出血起止日期即可。"
        },
        style = MaterialTheme.typography.bodyMedium,
        color = PillboxColor.OnSurfaceVariant,
    )
}

/** 服药期间：以实际记录为主，估算只作参考。 */
@Composable
private fun MedicationEstimateBody(estimate: PeriodEstimate) {
    val range = estimate.range
    val basis = estimate.basis

    Text(
        text = if (range != null) {
            "服药期间，预计下次出血：" + formatRange(range.start, range.end)
        } else {
            "服药期间暂不估算。"
        },
        style = MaterialTheme.typography.titleMedium,
        color = PillboxColor.OnSurface,
        modifier = Modifier.semantics {
            contentDescription = if (range != null) {
                "服药期间的估算参考：" + rangeDescription(range)
            } else {
                "服药期间暂不提供估算"
            }
        },
    )
    if (basis != null) {
        BasisText(basis)
    }
    Text(
        text = "服药期间以实际记录为准，估算只作参考，不代表用药效果或避孕结论。",
        style = MaterialTheme.typography.bodySmall,
        color = PillboxColor.OnSurfaceVariant,
    )
}

/** 依据行：列出参考了哪些历史记录与周期长度。 */
@Composable
private fun BasisText(basis: EstimateBasis) {
    val dates = basis.referenceStarts.joinToString("、") { formatDay(it) }
    val cycles = basis.referenceStarts.size - 1
    Text(
        text = "参考 " + cycles + " 次周期：" + dates + "；周期长度 " +
            basis.shortestCycle + "–" + basis.longestCycle + " 天。",
        style = MaterialTheme.typography.bodyMedium,
        color = PillboxColor.OnSurfaceVariant,
        modifier = Modifier.semantics {
            contentDescription = "估算依据：参考 " + cycles + " 次周期，周期长度 " +
                basis.shortestCycle + " 到 " + basis.longestCycle + " 天"
        },
    )
}

/** 日期范围文案，例如「12 月 12 日 – 12 月 14 日」。 */
private fun formatRange(start: LocalDate, end: LocalDate): String =
    if (start == end) formatDay(start) else formatDay(start) + " – " + formatDay(end)

/** 读屏用的范围说明：单日说「在 X 日」，区间说「在 X 日到 Y 日之间」。 */
private fun rangeDescription(range: DateRange): String =
    if (range.start == range.end) {
        "估算结果：预计下次出血在 " + formatDay(range.start)
    } else {
        "估算结果：预计下次出血在 " + formatDay(range.start) + " 到 " + formatDay(range.end) + " 之间"
    }