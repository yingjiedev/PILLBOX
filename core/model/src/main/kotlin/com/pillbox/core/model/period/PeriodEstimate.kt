package com.pillbox.core.model.period

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 可能的日期范围（闭区间）。
 *
 * 估算给出的是「可能落在哪几天」，不是一个确定的日期，
 * 因此用区间表达，并在 [EstimateBasis] 中说明区间为什么这么宽。
 */
data class DateRange(val start: LocalDate, val end: LocalDate) {

    init {
        require(!end.isBefore(start)) { "结束日 $end 不能早于开始日 $start" }
    }

    /** 该日期是否落在范围内。 */
    operator fun contains(date: LocalDate): Boolean = date >= start && date <= end

    /** 区间天数（含首尾）。 */
    val days: Int get() = ChronoUnit.DAYS.between(start, end).toInt() + 1
}

/**
 * 估算依据。
 *
 * 说明参考了哪些历史记录，以及由此得到的不确定性：
 * 周期长度的跨度越大，区间越宽，估算越不可靠。
 *
 * @param referenceStarts 参与计算的出血开始日（升序）。
 * @param cycleLengths 相邻两次出血开始日之间的天数（升序）。
 * @param spreadDays 最短与最长周期之差，单位为天。
 * @param lastStart 估算锚点：最近一次出血开始日。
 */
data class EstimateBasis(
    val referenceStarts: List<LocalDate>,
    val cycleLengths: List<Int>,
    val spreadDays: Int,
    val lastStart: LocalDate,
) {
    /** 最短的周期长度。 */
    val shortestCycle: Int get() = cycleLengths.minOrNull() ?: 0

    /** 最长的周期长度。 */
    val longestCycle: Int get() = cycleLengths.maxOrNull() ?: 0
}

/**
 * 估算的显示条件。
 *
 * 四种条件互斥，按固定优先级判定，
 * 每种条件在经期页有各自不同的说明。
 */
enum class EstimateCondition {

    /** 记录足够且周期长度稳定：给出范围与依据。 */
    SUFFICIENT,

    /** 记录足够但周期长度变化较大：给出范围，并说明不确定性更高。 */
    HIGHLY_VARIABLE,

    /** 历史不足或记录已过时：暂不给范围，说明还差什么。 */
    INSUFFICIENT_HISTORY,

    /** 服药期间：以实际记录为主，估算只作参考。 */
    ON_MEDICATION,
}

/**
 * 基于个人出血记录的日期估算。
 *
 * 估算只回答「下次出血可能从哪一天开始」，
 * 不推断排卵期或生育窗口。
 */
data class PeriodEstimate(

    /** 显示条件，决定经期页怎么说明这次估算。 */
    val condition: EstimateCondition,

    /** 可能的开始日期范围；历史不足时为 null。 */
    val range: DateRange?,

    /** 估算依据与不确定性；历史不足时为 null。 */
    val basis: EstimateBasis?,

    /** 已有的周期样本数。 */
    val sampleCount: Int,

    /** 给出估算所需的最少样本数。 */
    val requiredSamples: Int,

    /** 历史不足的具体原因；条件不是 [EstimateCondition.INSUFFICIENT_HISTORY] 时为 null。 */
    val shortageReason: ShortageReason? = null,
) {
    /** 历史不足的具体原因。 */
    enum class ShortageReason {
        /** 周期样本还不够。 */
        NOT_ENOUGH_CYCLES,

        /** 最近一次记录距今太久，估算已经过时。 */
        RECORD_TOO_OLD,
    }

    /** 这次估算是否给出了日期范围。 */
    val hasRange: Boolean get() = range != null
}

/**
 * 由历史出血记录计算下次出血的日期范围。
 *
 * 只用「相邻两次出血开始日之间的天数」作为周期样本：
 * 出血区间的结束日不参与周期长度，避免记录习惯影响估算。
 *
 * 计算是纯函数，不读系统时间也不读存储，便于用固定日期验证。
 */
object PeriodEstimator {

    /** 给出估算所需的最少周期样本数。 */
    const val MIN_SAMPLES: Int = 3

    /** 参与计算的最大周期样本数，取最近若干次。 */
    const val MAX_SAMPLES: Int = 6

    /** 周期长度跨度超过该天数时视为变化较大。 */
    const val VARIABLE_SPREAD_DAYS: Int = 7

    /** 合理周期长度的下限（天）。 */
    const val MIN_CYCLE_DAYS: Int = 15

    /** 合理周期长度的上限（天）。 */
    const val MAX_CYCLE_DAYS: Int = 60

    /**
     * 计算估算结果。
     *
     * 条件判定优先级（互斥）：
     *
     * 1. 样本不足 → [EstimateCondition.INSUFFICIENT_HISTORY]（周期样本不够）。
     * 2. 估算区间已整体过去 → [EstimateCondition.INSUFFICIENT_HISTORY]（记录过时）。
     * 3. 服药期间 → [EstimateCondition.ON_MEDICATION]，估算只作参考，实际记录优先。
     * 4. 周期长度跨度大 → [EstimateCondition.HIGHLY_VARIABLE]。
     * 5. 其余 → [EstimateCondition.SUFFICIENT]。
     *
     * @param periods 全部出血区间（含仍在进行的）。
     * @param today 今天，用于判断记录是否已经过时。
     * @param onMedication 是否处于服药期间。
     */
    fun estimate(
        periods: List<BleedingPeriod>,
        today: LocalDate,
        onMedication: Boolean,
    ): PeriodEstimate {
        val starts = periods.map { it.startDate }
            .filter { !it.isAfter(today) }
            .distinct()
            .sorted()

        // 相邻两次出血开始日之间的天数即周期长度；明显不合理的间隔不计入样本。
        val samples = starts.zipWithNext()
            .map { (from, to) ->
                CycleSample(
                    start = from,
                    nextStart = to,
                    length = ChronoUnit.DAYS.between(from, to).toInt(),
                )
            }
            .filter { it.length in MIN_CYCLE_DAYS..MAX_CYCLE_DAYS }

        if (samples.size < MIN_SAMPLES) {
            return PeriodEstimate(
                condition = EstimateCondition.INSUFFICIENT_HISTORY,
                range = null,
                basis = null,
                sampleCount = samples.size,
                requiredSamples = MIN_SAMPLES,
                shortageReason = PeriodEstimate.ShortageReason.NOT_ENOUGH_CYCLES,
            )
        }

        val used = samples.takeLast(MAX_SAMPLES)
        val cycleLengths = used.map { it.length }
        val shortest = cycleLengths.min()
        val longest = cycleLengths.max()
        val spread = longest - shortest

        // 锚点是最近一次出血开始日；进行中的区间也用它作为锚点，
        // 此时给出的是「本次出血之后的那一次」的参考范围。
        val lastStart = starts.last()

        val basis = EstimateBasis(
            referenceStarts = used.map { it.start } + used.last().nextStart,
            cycleLengths = cycleLengths,
            spreadDays = spread,
            lastStart = lastStart,
        )

        // 估算区间：锚点之后的最短与最长周期之间。
        val range = DateRange(
            start = lastStart.plusDays(shortest.toLong()),
            end = lastStart.plusDays(longest.toLong()),
        )

        // 整个区间都已过去，说明最近一次记录太久远，估算已不适用。
        if (range.end.isBefore(today)) {
            return PeriodEstimate(
                condition = EstimateCondition.INSUFFICIENT_HISTORY,
                range = null,
                basis = basis,
                sampleCount = used.size,
                requiredSamples = MIN_SAMPLES,
                shortageReason = PeriodEstimate.ShortageReason.RECORD_TOO_OLD,
            )
        }

        val condition = when {
            onMedication -> EstimateCondition.ON_MEDICATION
            spread > VARIABLE_SPREAD_DAYS -> EstimateCondition.HIGHLY_VARIABLE
            else -> EstimateCondition.SUFFICIENT
        }

        return PeriodEstimate(
            condition = condition,
            range = range,
            basis = basis,
            sampleCount = used.size,
            requiredSamples = MIN_SAMPLES,
        )
    }

    /** 一个周期样本：两次出血开始日之间的间隔。 */
    private data class CycleSample(
        val start: LocalDate,
        val nextStart: LocalDate,
        val length: Int,
    )
}
