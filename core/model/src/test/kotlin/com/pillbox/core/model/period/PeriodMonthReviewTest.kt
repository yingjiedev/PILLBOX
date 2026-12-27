package com.pillbox.core.model.period

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeriodMonthReviewTest {
    @Test
    fun `S5 跨月区间各计两天`() {
        val records = PeriodRecords(periods = listOf(bleeding("BL-1", "2026-11-29", "2026-12-02")))
        val today = LocalDate.parse("2026-12-07")

        val november = records.reviewMonth(YearMonth.of(2026, 11), today)
        val december = records.reviewMonth(YearMonth.of(2026, 12), today)

        assertEquals(dates("2026-11-29", "2026-11-30"), november.bleedingByDate.keys)
        assertEquals(dates("2026-12-01", "2026-12-02"), december.bleedingByDate.keys)
    }

    @Test
    fun `重叠只计一个日期但保留当天的所有原记录`() {
        val first = bleeding("first", "2026-11-29", "2026-12-02")
        val second = bleeding("second", "2026-12-02", "2026-12-03")
        val records = PeriodRecords(periods = listOf(first, second))

        val review = records.reviewMonth(YearMonth.of(2026, 12), LocalDate.parse("2026-12-07"))

        assertEquals(dates("2026-12-01", "2026-12-02", "2026-12-03"), review.bleedingByDate.keys)
        assertEquals(listOf(first, second), review.bleedingByDate[LocalDate.parse("2026-12-02")])
    }

    @Test
    fun `持续中按本地今天截断且未来月份为空`() {
        val ongoing = bleeding("ongoing", "2026-12-30")
        val records = PeriodRecords(periods = listOf(ongoing))
        val instant = Instant.parse("2027-01-01T02:00:00Z")
        val shanghai = instant.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate()
        val newYork = instant.atZone(ZoneId.of("America/New_York")).toLocalDate()

        assertEquals(dates("2026-12-30", "2026-12-31"), records
            .reviewMonth(YearMonth.of(2026, 12), shanghai).bleedingByDate.keys)
        assertEquals(dates("2027-01-01"), records
            .reviewMonth(YearMonth.of(2027, 1), shanghai).bleedingByDate.keys)
        assertTrue(records.reviewMonth(YearMonth.of(2027, 1), newYork).bleedingByDate.isEmpty())
        assertTrue(records.reviewMonth(YearMonth.of(2027, 2), shanghai).bleedingByDate.isEmpty())
        assertNull(ongoing.endDate)
    }

    @Test
    fun `已结束区间包含闰日和跨年首尾`() {
        val records = PeriodRecords(periods = listOf(
            bleeding("year", "2027-12-31", "2028-01-01"),
            bleeding("leap", "2028-02-28", "2028-03-01"),
        ))
        val today = LocalDate.parse("2028-03-05")

        assertEquals(dates("2027-12-31"), records.reviewMonth(YearMonth.of(2027, 12), today).bleedingByDate.keys)
        assertEquals(dates("2028-01-01"), records.reviewMonth(YearMonth.of(2028, 1), today).bleedingByDate.keys)
        assertEquals(dates("2028-02-28", "2028-02-29"), records.reviewMonth(YearMonth.of(2028, 2), today).bleedingByDate.keys)
        assertEquals(dates("2028-03-01"), records.reviewMonth(YearMonth.of(2028, 3), today).bleedingByDate.keys)
    }

    @Test
    fun `快记只统计本月已填写的日期并保持日期升序`() {
        val multiple = SymptomDay(LocalDate.parse("2026-12-07"), pain = PainLevel.MILD, mood = MoodLevel.CALM)
        val noPain = SymptomDay(LocalDate.parse("2026-12-06"), pain = PainLevel.NONE)
        val blank = SymptomDay(LocalDate.parse("2026-12-05"))
        val previous = SymptomDay(LocalDate.parse("2026-11-30"), sleep = SleepLevel.GOOD)
        val records = PeriodRecords(symptoms = listOf(multiple, blank, previous, noPain))
        val today = LocalDate.parse("2026-12-07")

        assertEquals(listOf(noPain, multiple), records.reviewMonth(YearMonth.of(2026, 12), today).symptomDays)
        assertEquals(listOf(previous), records.reviewMonth(YearMonth.of(2026, 11), today).symptomDays)
        assertTrue(records.reviewMonth(YearMonth.of(2027, 1), today).symptomDays.isEmpty())
    }

    private fun bleeding(id: String, start: String, end: String? = null) =
        BleedingPeriod(id, LocalDate.parse(start), end?.let(LocalDate::parse))

    private fun dates(vararg values: String): Set<LocalDate> = values.map(LocalDate::parse).toSet()
}
