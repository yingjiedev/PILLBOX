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

/** 一个周期样本：相邻两次出血开始日之间的间隔。 */
data class CycleSample(
    val start: LocalDate,
    val nextStart: LocalDate,
    val length: Int,
)

/**
 * 估算依据。
 *
 * 说明参考了哪些历史记录，以及由此得到的不确定性：
 * 周期长度的跨度越大，区间越宽，估算越不可靠。
 *
 * @param samples 参与计算的周期样本（按时间升序）。
 * @param spreadDays 最短与最长周期之差，单位为天。
 * @param lastStart 估算锚点：最近一段出血的开始日。
 */
data class EstimateBasis(
    val samples: List<CycleSample>,
    val spreadDays: Int,
    val lastStart: LocalDate,
) {
    /** 参与计算的出血开始日（升序、去重）。 */
    val referenceStarts: List<LocalDate>
        get() = samples.flatMap { listOf(it.start, it.nextStart) }.distinct()

    /** 周期长度（与 [samples] 同序）。 */
    val cycleLengths: List<Int> get() = samples.map { it.length }

    /** 最短的周期长度。 */
    val shortestCycle: Int get() = cycleLengths.minOrNull() ?: 0

    /** 最长的周期长度。 */
    val longestCycle: Int get() = cycleLengths.maxOrNull() ?: 0
}

/**
 * 估算的显示条件。
 *
 * 各条件互斥，按固定优先级判定，
 * 每种条件在经期页有各自不同的说明。
 */
enum class EstimateCondition {

    /** 经期或药盒记录尚不可用，不判断样本数量或服药状态。 */
    DATA_UNAVAILABLE,

    /** 记录足够且周期长度稳定：给出范围与依据。 */
    SUFFICIENT,

    /** 记录足够但周期长度变化较大：给出范围，并说明不确定性更高。 */
    HIGHLY_VARIABLE,

    /** 历史不足或记录已过时：暂不给范围，说明还差什么。 */
    INSUFFICIENT_HISTORY,

    /** 服药期间：以实际记录为主，不给估算范围。 */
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

    /** 可能的开始日期范围；历史不足或服药期间为 null。 */
    val range: DateRange?,

    /** 估算依据与不确定性；历史不足时为 null。 */
    val basis: EstimateBasis?,

    /** 已有的周期样本数。记录不可用时占位为 0，不用于显示。 */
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
 * 互相重叠的出血区间先合并成一段，避免同一次出血被记成两段而把周期算短。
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

    /** 周期完全稳定时区间的最小宽度（天），避免把估算说成一个确定日期。 */
    const val MIN_RANGE_DAYS: Int = 3

    /**
     * 计算估算结果。
     *
     * 条件判定优先级（互斥）：
     *
     * 1. 服药期间 → [EstimateCondition.ON_MEDICATION]，不给范围，以实际记录为准。
     * 2. 样本不足 → [EstimateCondition.INSUFFICIENT_HISTORY]（周期样本不够）。
     * 3. 估算区间已整体过去 → [EstimateCondition.INSUFFICIENT_HISTORY]（记录过时）。
     * 4. 周期长度跨度大 → [EstimateCondition.HIGHLY_VARIABLE]。
     * 5. 其余 → [EstimateCondition.SUFFICIENT]。
     *
     * 给出的范围至少 [MIN_RANGE_DAYS] 天，且起点不早于 [today]：
     * 已经进入估算窗口时只给出剩下的可能日期。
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
        val starts = bleedingStarts(periods, today)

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

        val used = samples.takeLast(MAX_SAMPLES)
        val basis = if (used.size >= MIN_SAMPLES) {
            EstimateBasis(
                samples = used,
                spreadDays = used.maxOf { it.length } - used.minOf { it.length },
                lastStart = starts.last(),
            )
        } else null

        if (onMedication) {
            return PeriodEstimate(
                condition = EstimateCondition.ON_MEDICATION,
                range = null,
                basis = basis,
                sampleCount = used.size,
                requiredSamples = MIN_SAMPLES,
            )
        }

        if (basis == null) {
            return PeriodEstimate(
                condition = EstimateCondition.INSUFFICIENT_HISTORY,
                range = null,
                basis = null,
                sampleCount = samples.size,
                requiredSamples = MIN_SAMPLES,
                shortageReason = PeriodEstimate.ShortageReason.NOT_ENOUGH_CYCLES,
            )
        }

        // 锚点取合并后的最近一段出血开始日，与周期样本链保持一致；
        // 进行中的区间也用它作为锚点，此时给出的是「本次出血之后的那一次」的参考范围。
        val earliest = basis.lastStart.plusDays(basis.shortestCycle.toLong())
        val latest = basis.lastStart.plusDays(basis.longestCycle.toLong())

        // 整个区间都已过去，说明最近一次记录太久远，估算已不适用。
        if (latest.isBefore(today)) {
            return PeriodEstimate(
                condition = EstimateCondition.INSUFFICIENT_HISTORY,
                range = null,
                basis = basis,
                sampleCount = used.size,
                requiredSamples = MIN_SAMPLES,
                shortageReason = PeriodEstimate.ShortageReason.RECORD_TOO_OLD,
            )
        }

        // 起点不早于今天：窗口已经开始时只保留剩下的可能日期。
        var start = if (earliest.isBefore(today)) today else earliest
        var end = latest

        // 周期完全稳定时区间会收敛成一天：向前后补足最小宽度，
        // 避免把估算说成某一个确定的日期。起点仍不早于今天。
        val deficit = MIN_RANGE_DAYS - (ChronoUnit.DAYS.between(start, end).toInt() + 1)
        if (deficit > 0) {
            val back = minOf((deficit / 2).toLong(), ChronoUnit.DAYS.between(today, start))
            start = start.minusDays(back)
            end = end.plusDays(deficit - back)
        }
        val range = DateRange(start = start, end = end)

        val condition = when {
            basis.spreadDays > VARIABLE_SPREAD_DAYS -> EstimateCondition.HIGHLY_VARIABLE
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

    /**
     * 每段出血的起始日（升序）。
     *
     * 重叠或共享同一天的区间合并为一段，取最早的开始日。
     * 进行中的区间没有结束日，按开始日当天计，避免它把之后的历史记录一并吞掉。
     */
    private fun bleedingStarts(periods: List<BleedingPeriod>, today: LocalDate): List<LocalDate> {
        val episodes = periods
            .filter { !it.startDate.isAfter(today) }
            .map { period ->
                val end = period.endDate?.takeIf { !it.isBefore(period.startDate) } ?: period.startDate
                period.startDate to end
            }
            .sortedBy { it.first }

        val merged = mutableListOf<Pair<LocalDate, LocalDate>>()
        for ((start, end) in episodes) {
            val last = merged.lastOrNull()
            if (last != null && !start.isAfter(last.second)) {
                if (end.isAfter(last.second)) {
                    merged[merged.lastIndex] = last.first to end
                }
            } else {
                merged += start to end
            }
        }
        return merged.map { it.first }
    }
}
