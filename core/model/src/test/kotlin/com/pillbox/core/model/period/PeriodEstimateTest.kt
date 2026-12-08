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
 * 以日期范围展示估算并说明依据与不确定性。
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
        // 锚点是 11-24，周期 28 天：下次预计从 12-22 开始，到 12-22 结束。
        assertEquals(LocalDate.of(2026, 12, 22), range!!.start)
        assertEquals(LocalDate.of(2026, 12, 22), range.end)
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
    fun `服药期间标记为以实际记录为主`() {
        val estimate = PeriodEstimator.estimate(stableHistory(), today, onMedication = true)

        assertEquals(EstimateCondition.ON_MEDICATION, estimate.condition)
        // 服药期间仍给出参考范围，但条件单独标明。
        assertNotNull(estimate.range)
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
    fun `估算依据列出参考的记录与周期长度`() {
        val estimate = PeriodEstimator.estimate(stableHistory(), today, onMedication = false)

        val basis = estimate.basis
        assertNotNull(basis)
        // 三次周期对应四个开始日。
        assertEquals(4, basis!!.referenceStarts.size)
        assertEquals(listOf(28, 28, 28), basis.cycleLengths)
        assertEquals(LocalDate.of(2026, 11, 24), basis.lastStart)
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
    fun `跨度大的历史不会被算成两个周期`() {
        // 同一天的两段出血不构成一次周期。
        val history = listOf(
            period("bl_1", LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 5)),
            period("bl_1b", LocalDate.of(2026, 10, 2), LocalDate.of(2026, 10, 4)),
            period("bl_2", LocalDate.of(2026, 10, 29), LocalDate.of(2026, 11, 2)),
        )

        val estimate = PeriodEstimator.estimate(history, today, onMedication = false)

        // 只有 28 天这一段算作周期样本。
        assertEquals(1, estimate.sampleCount)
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
        assertEquals(LocalDate.of(2027, 2, 9), estimate.range!!.start)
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

        // 锚点是 12-05，下次预计从 2027-01-02 开始。
        assertEquals(LocalDate.of(2026, 12, 5), estimate.basis!!.lastStart)
        assertEquals(LocalDate.of(2027, 1, 2), estimate.range!!.start)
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