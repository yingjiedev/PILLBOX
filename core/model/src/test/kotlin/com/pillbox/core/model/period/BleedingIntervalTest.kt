package com.pillbox.core.model.period

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BleedingPeriodTest {

    @Test
    fun completedSummaryIncludesBothEndpointsAndLeapDay() {
        fun days(start: String, end: String) =
            PeriodTodaySummary.LastEnded(LocalDate.parse(start), LocalDate.parse(end), daysSinceEnd = 2).durationDays

        assertEquals(1L, days("2026-12-27", "2026-12-27"))
        assertEquals(5L, days("2026-12-21", "2026-12-25"))
        assertEquals(3L, days("2024-02-28", "2024-03-01"))
        assertEquals(2L, days("2026-12-31", "2027-01-01"))
    }

    /** 展示用的参考日；已结束区间忽略它。 */
    private val asOf: LocalDate = LocalDate.of(2026, 12, 7)

    @Test
    fun `持续中的区间 endDate 为空`() {
        val period = BleedingPeriod(id = "bl_02", startDate = LocalDate.of(2026, 12, 6))
        assertTrue(period.isOngoing)
        assertNull(period.endDate)
    }

    @Test
    fun `持续中的区间展开到参考日且不写回结束日`() {
        val period = BleedingPeriod(id = "bl_02", startDate = LocalDate.of(2026, 12, 4))

        val dates = period.dates(asOf = asOf)

        assertEquals(4, dates.size)
        assertEquals(LocalDate.of(2026, 12, 7), dates.last())
        assertNull(period.endDate)
    }

    @Test
    fun `已结束区间覆盖首尾日期`() {
        val period = BleedingPeriod(
            id = "bl_01",
            startDate = LocalDate.of(2026, 11, 29),
            endDate = LocalDate.of(2026, 12, 2),
        )
        assertFalse(period.isOngoing)
        assertEquals(4, period.dates(asOf = asOf).size)
        assertEquals(LocalDate.of(2026, 11, 29), period.dates(asOf = asOf).first())
        assertEquals(LocalDate.of(2026, 12, 2), period.dates(asOf = asOf).last())
    }

    @Test
    fun `跨月区间覆盖完整天数`() {
        val period = BleedingPeriod(
            id = "bl_01",
            startDate = LocalDate.of(2026, 11, 30),
            endDate = LocalDate.of(2026, 12, 2),
        )
        assertEquals(3, period.dates(asOf = asOf).size)
    }

    @Test
    fun `跨年区间覆盖完整天数`() {
        val period = BleedingPeriod(
            id = "bl_03",
            startDate = LocalDate.of(2026, 12, 29),
            endDate = LocalDate.of(2027, 1, 3),
        )
        assertEquals(6, period.dates(asOf = asOf).size)
        assertEquals(LocalDate.of(2027, 1, 3), period.dates(asOf = asOf).last())
    }
}

class SymptomDayTest {

    @Test
    fun `全部未填写时判定为空`() {
        assertTrue(SymptomDay(date = LocalDate.of(2026, 12, 7)).isEmpty)
    }

    @Test
    fun `主动选择无痛经时不算空`() {
        val day = SymptomDay(
            date = LocalDate.of(2026, 12, 7),
            pain = PainLevel.NONE,
        )
        assertFalse(day.isEmpty)
    }

    @Test
    fun `未填写与显式值是不同的状态`() {
        val unfilled = SymptomDay(date = LocalDate.of(2026, 12, 7))
        val explicitNone = SymptomDay(date = LocalDate.of(2026, 12, 7), pain = PainLevel.NONE)

        assertNull(unfilled.pain)
        assertEquals(PainLevel.NONE, explicitNone.pain)
    }
}
