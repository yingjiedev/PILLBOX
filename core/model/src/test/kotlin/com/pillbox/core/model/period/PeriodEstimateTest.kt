package com.pillbox.core.model.period

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 基于个人出血记录的日期估算。
 *
 * 对应 Issue #11 的验收条件：
 * 为足够记录、历史不足、记录变化较大和服药期间分别定义显示条件；
 * 以日期范围展示估算并说明依据与不确定性，不承诺某一个确定的日期。
 */
class PeriodEstimateTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 7)

    /** 造一段已结束的出血区间。 */
    private fun period(id: String, start: LocalDate, end: LocalDate): BleedingPeriod =
        BleedingPeriod(id = id, startDate = start, endDate = end)

    /** 三次周期长度均为 28 天的历史记录。 */
    private fun stableHistory(): List<BleedingPeriod> = listOf(
        period("bl_1", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 5)),
        period("bl_2", LocalDate.of(2026, 9, 29), LocalDate.of(2026, 10, 3)),
        period("bl_3", LocalDate.of(2026, 10, 27), LocalDate.of(2026, 10, 31)),
        period("bl_4", LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 28)),
    )

    @Test
    fun `记录足够时给出下次出血的日期范围`() {
        val estimate = PeriodEstimator.estimate(stableHistory(), today, onMedication = false)

        assertEquals(EstimateCondition.SUFFICIENT, estimate.condition)
        val range = estimate.range
        assertNotNull(range)
        // 锚点是 11-24，周期稳定在 28 天：区间仍至少 3 天，不收敛成单日。
        assertEquals(LocalDate.of(2026, 12, 21), range!!.start)
        assertEquals(LocalDate.of(2026, 12, 23), range.end)
        assertEquals(PeriodEstimator.MIN_RANGE_DAYS, range.days)
    }

    @Test
    fun `周期长度不同时给出更宽的区间`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 5)),
            period("bl_2", LocalDate.of(2026, 9, 29), LocalDate.of(2026, 10, 3)),
            period("bl_3", LocalDate.of(2026, 10, 27), LocalDate.of(2026, 10, 31)),
            period("bl_4", LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 25)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        val range = estimate.range
        assertNotNull(range)
        // 周期 25–28 天：区间覆盖 12-16 到 12-19。
        assertEquals(LocalDate.of(2026, 12, 16), range!!.start)
        assertEquals(LocalDate.of(2026, 12, 19), range.end)
        assertEquals(4, range.days)
    }

    @Test
    fun `历史不足时不给出范围并说明还差几次`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 10, 27), LocalDate.of(2026, 10, 31)),
            period("bl_2", LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 28)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        assertEquals(EstimateCondition.INSUFFICIENT_HISTORY, estimate.condition)
        assertNull(estimate.range)
        assertEquals(1, estimate.sampleCount)
        assertEquals(PeriodEstimator.MIN_SAMPLES, estimate.requiredSamples)
        assertEquals(
            PeriodEstimate.ShortageReason.NOT_ENOUGH_CYCLES,
            estimate.shortageReason,
        )
    }

    @Test
    fun `只有一段记录时不给出范围`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 28)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        assertEquals(EstimateCondition.INSUFFICIENT_HISTORY, estimate.condition)
        assertEquals(0, estimate.sampleCount)
        assertNull(estimate.range)
    }

    @Test
    fun `完全没有记录时不算估算`() {
        val estimate = PeriodEstimator.estimate(emptyList(), today, onMedication = false)

        assertEquals(EstimateCondition.INSUFFICIENT_HISTORY, estimate.condition)
        assertNull(estimate.range)
        assertEquals(0, estimate.sampleCount)
    }

    @Test
    fun `周期跨度大时标记为变化较大`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 5)),
            period("bl_2", LocalDate.of(2026, 8, 29), LocalDate.of(2026, 9, 2)),
            period("bl_3", LocalDate.of(2026, 9, 26), LocalDate.of(2026, 9, 30)),
            period("bl_4", LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 24)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        assertEquals(EstimateCondition.HIGHLY_VARIABLE, estimate.condition)
        assertNotNull(estimate.range)
        // 周期 28 天与 55 天：跨度 27 天，区间宽 28 天。
        assertEquals(27, estimate.basis!!.spreadDays)
        assertEquals(28, estimate.range!!.days)
    }

    @Test
    fun `周期跨度正好七天时不标记为变化较大`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 5)),
            period("bl_2", LocalDate.of(2026, 9, 29), LocalDate.of(2026, 10, 3)),
            period("bl_3", LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 7)),
            period("bl_4", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        // 周期 28、35、28 天，跨度正好 7 天：仍按稳定处理。
        assertEquals(7, estimate.basis!!.spreadDays)
        assertEquals(EstimateCondition.SUFFICIENT, estimate.condition)
    }

    @Test
    fun `服药时历史不足或过时都优先说明以实际记录为准`() {
        for (periods in listOf(emptyList(), stableHistory())) {
            val result = PeriodEstimator.estimate(periods, today.plusYears(1), onMedication = true)
            assertEquals(EstimateCondition.ON_MEDICATION, result.condition)
            assertNull(result.shortageReason)
            assertNull(result.range)
        }
    }

    @Test
    fun `服药期间不给估算范围`() {
        val estimate = PeriodEstimator.estimate(stableHistory(), today, onMedication = true)

        assertEquals(EstimateCondition.ON_MEDICATION, estimate.condition)
        // 服药期间以实际记录为主，不给出日期范围。
        assertNull(estimate.range)
        assertNotNull(estimate.basis)
    }

    @Test
    fun `记录太久远时说明估算已过时`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2025, 9, 1), LocalDate.of(2025, 9, 5)),
            period("bl_2", LocalDate.of(2025, 9, 29), LocalDate.of(2025, 10, 3)),
            period("bl_3", LocalDate.of(2025, 10, 27), LocalDate.of(2025, 10, 31)),
            period("bl_4", LocalDate.of(2025, 11, 24), LocalDate.of(2025, 11, 28)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        assertEquals(EstimateCondition.INSUFFICIENT_HISTORY, estimate.condition)
        assertNull(estimate.range)
        assertEquals(
            PeriodEstimate.ShortageReason.RECORD_TOO_OLD,
            estimate.shortageReason,
        )
    }

    @Test
    fun `估算区间结束日正好是今天时不算过时`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 8, 17), LocalDate.of(2026, 8, 21)),
            period("bl_2", LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 18)),
            period("bl_3", LocalDate.of(2026, 10, 12), LocalDate.of(2026, 10, 16)),
            period("bl_4", LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 13)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        // 锚点 11-09 + 28 天正好是今天：窗口还没过去，仍给范围。
        assertEquals(EstimateCondition.SUFFICIENT, estimate.condition)
        assertEquals(today, estimate.range!!.start)
        assertTrue(estimate.range!!.days >= PeriodEstimator.MIN_RANGE_DAYS)
    }

    @Test
    fun `区间起点早于今天时只给出剩下的日期`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 5)),
            period("bl_2", LocalDate.of(2026, 8, 15), LocalDate.of(2026, 8, 19)),
            period("bl_3", LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 13)),
            period("bl_4", LocalDate.of(2026, 10, 20), LocalDate.of(2026, 10, 24)),
        )

        // 周期 45、25、41 天；今天 11-25 已进入 11-14 到 12-04 的窗口。
        val estimate = PeriodEstimator.estimate(
            history,
            LocalDate.of(2026, 11, 25),
            onMedication = false,
        )

        assertEquals(EstimateCondition.HIGHLY_VARIABLE, estimate.condition)
        // 起点不早于今天，不会给已经过去的日期标估算。
        assertEquals(LocalDate.of(2026, 11, 25), estimate.range!!.start)
        assertEquals(LocalDate.of(2026, 12, 4), estimate.range!!.end)
    }

    @Test
    fun `估算依据列出参考的记录与周期长度`() {
        val estimate = PeriodEstimator.estimate(stableHistory(), today, onMedication = false)

        val basis = estimate.basis
        assertNotNull(basis)
        // 三次周期对应四个开始日。
        assertEquals(4, basis!!.referenceStarts.size)
        assertEquals(listOf(28, 28, 28), basis.cycleLengths)
        assertEquals(LocalDate.of(2026, 11, 24), basis.lastStart)
        assertNotNull(basis.samples.firstOrNull { it.start == LocalDate.of(2026, 9, 29) })
    }

    @Test
    fun `只取最近若干次周期参与计算`() {
        val history = mutableListOf<BleedingPeriod>()
        var start = LocalDate.of(2025, 1, 1)
        repeat(9) { index ->
            history += period("bl_$index", start, start.plusDays(4))
            start = start.plusDays(28)
        }

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        assertEquals(PeriodEstimator.MAX_SAMPLES, estimate.sampleCount)
        assertEquals(PeriodEstimator.MAX_SAMPLES, estimate.basis!!.cycleLengths.size)
    }

    @Test
    fun `进行中的区间不会吞掉之后的历史记录`() {
        // 补录一段没有结束日的出血：它不能与之后已结束的区间合并成一段。
        val history = stableHistory() + BleedingPeriod(
            id = "bl_open",
            startDate = LocalDate.of(2026, 8, 4),
            endDate = null,
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        assertEquals(4, estimate.sampleCount)
        assertEquals(listOf(28, 28, 28, 28), estimate.basis!!.cycleLengths)
        assertEquals(LocalDate.of(2026, 11, 24), estimate.basis!!.lastStart)
    }

    @Test
    fun `重叠的出血记录不会把锚点往后推`() {
        // 同一次出血被记成两段：11-24 起的一段与 11-26 起的重叠段。
        val history = stableHistory() + period(
            "bl_overlap",
            LocalDate.of(2026, 11, 26),
            LocalDate.of(2026, 11, 30),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        // 合并后锚点仍是 11-24，周期样本不受重叠段影响。
        assertEquals(LocalDate.of(2026, 11, 24), estimate.basis!!.lastStart)
        assertEquals(listOf(28, 28, 28), estimate.basis!!.cycleLengths)
        assertEquals(LocalDate.of(2026, 12, 21), estimate.range!!.start)
    }

    @Test
    fun `重叠记录不会被算成两个周期`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 9, 3), LocalDate.of(2026, 9, 7)),
            period("bl_2", LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 5)),
            period("bl_2b", LocalDate.of(2026, 10, 2), LocalDate.of(2026, 10, 4)),
            period("bl_3", LocalDate.of(2026, 10, 29), LocalDate.of(2026, 11, 2)),
            period("bl_4", LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 30)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        // 10-02 的重叠段并入 10-01 起的同一段，周期仍是 28 / 28 / 28 天。
        assertEquals(listOf(28, 28, 28), estimate.basis!!.cycleLengths)
        assertEquals(LocalDate.of(2026, 11, 26), estimate.basis!!.lastStart)
        assertEquals(3, estimate.sampleCount)
    }

    @Test
    fun `跨月与跨年的周期长度按真实日期计算`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 10, 20), LocalDate.of(2026, 10, 24)),
            period("bl_2", LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 21)),
            period("bl_3", LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 19)),
            period("bl_4", LocalDate.of(2027, 1, 12), LocalDate.of(2027, 1, 16)),
        )

        val estimate = PeriodEstimator.estimate(history, LocalDate.of(2027, 1, 20), onMedication = false)

        assertEquals(EstimateCondition.SUFFICIENT, estimate.condition)
        assertEquals(listOf(28, 28, 28), estimate.basis!!.cycleLengths)
        assertEquals(LocalDate.of(2027, 2, 8), estimate.range!!.start)
        assertEquals(LocalDate.of(2027, 2, 10), estimate.range!!.end)
    }

    @Test
    fun `闰日参与的周期长度按真实日期计算`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2028, 1, 25), LocalDate.of(2028, 1, 29)),
            period("bl_2", LocalDate.of(2028, 2, 22), LocalDate.of(2028, 2, 26)),
            period("bl_3", LocalDate.of(2028, 3, 21), LocalDate.of(2028, 3, 25)),
            period("bl_4", LocalDate.of(2028, 4, 18), LocalDate.of(2028, 4, 22)),
        )

        // 2 月有 29 天，2-22 到 3-21 是 28 天。
        val estimate = PeriodEstimator.estimate(history, LocalDate.of(2028, 4, 25), onMedication = false)

        assertEquals(listOf(28, 28, 28), estimate.basis!!.cycleLengths)
    }

    @Test
    fun `不合理的长度间隔不计入周期样本`() {
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 5)),
            period("bl_2", LocalDate.of(2026, 10, 8), LocalDate.of(2026, 10, 12)),
            period("bl_3", LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 24)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        // 只有 10-01 → 11-20 这段合理间隔算作周期，10-01 → 10-08 太短不计。
        assertEquals(1, estimate.sampleCount)
        assertEquals(EstimateCondition.INSUFFICIENT_HISTORY, estimate.condition)
    }

    @Test
    fun `进行中的区间用开始日作为锚点`() {
        val history = stableHistory() + BleedingPeriod(
            id = "bl_5",
            startDate = LocalDate.of(2026, 12, 5),
            endDate = null,
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        // 锚点是 12-05，下次预计从 2027-01-02 前后开始。
        assertEquals(LocalDate.of(2026, 12, 5), estimate.basis!!.lastStart)
        assertEquals(LocalDate.of(2027, 1, 1), estimate.range!!.start)
        assertEquals(LocalDate.of(2027, 1, 3), estimate.range!!.end)
    }

    @Test
    fun `未来的开始日不影响估算`() {
        val history = stableHistory() + BleedingPeriod(
            id = "bl_future",
            startDate = LocalDate.of(2026, 12, 20),
            endDate = LocalDate.of(2026, 12, 24),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        assertEquals(LocalDate.of(2026, 11, 24), estimate.basis!!.lastStart)
        assertTrue(estimate.basis!!.referenceStarts.none { it.isAfter(today) })
    }
}
