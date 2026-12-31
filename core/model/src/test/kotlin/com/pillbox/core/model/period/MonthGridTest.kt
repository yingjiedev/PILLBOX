package com.pillbox.core.model.period

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

class MonthGridTest {

    @Test
    fun `2026 年 12 月按真实星期生成`() {
        val grid = MonthGrid(YearMonth.of(2026, 12))

        // 2026-12-01 是周二，周一开头因此留 1 格。
        assertEquals(1, grid.leadingBlanks)
        assertEquals(31, grid.daysInMonth)
        assertEquals(5, grid.rows)
        assertEquals(35, grid.cells().size)

        val first = grid.dateAt(0, 1)!!
        assertEquals(LocalDate.of(2026, 12, 1), first)
        assertEquals(DayOfWeek.TUESDAY, first.dayOfWeek)

        // 验收 F1：12 月 31 日为周四。
        val last = grid.cells().last { it != null }!!
        assertEquals(LocalDate.of(2026, 12, 31), last)
        assertEquals(DayOfWeek.THURSDAY, last.dayOfWeek)
    }

    @Test
    fun `闰年 2 月包含 2 月 29 日`() {
        val grid = MonthGrid(YearMonth.of(2028, 2))

        assertEquals(29, grid.daysInMonth)
        assertEquals(29, grid.cells().count { it != null })
        assertTrue(grid.cells().contains(LocalDate.of(2028, 2, 29)))
        assertEquals(LocalDate.of(2028, 2, 29), grid.cells().last { it != null })
    }

    @Test
    fun `平年 2 月没有 29 日`() {
        val grid = MonthGrid(YearMonth.of(2027, 2))

        assertEquals(28, grid.daysInMonth)
        assertEquals(28, grid.cells().count { it != null })
        assertEquals(LocalDate.of(2027, 2, 28), grid.cells().last { it != null })
    }

    @Test
    fun `从 12 月切到次年 1 月不跳月`() {
        val december = MonthGrid(YearMonth.of(2026, 12))
        val january = MonthGrid(YearMonth.of(2027, 1))

        assertEquals(LocalDate.of(2026, 12, 31), december.cells().last { it != null })
        assertEquals(LocalDate.of(2027, 1, 1), january.cells().first { it != null })
        assertEquals(31, january.daysInMonth)
        // 2027-01-01 是周五，留 4 格。
        assertEquals(4, january.leadingBlanks)
    }

    @Test
    fun `每月第一天为周一且为 28 天时正好四行`() {
        // 2027-02-01 是周一，28 天，无留白。
        val grid = MonthGrid(YearMonth.of(2027, 2))

        assertEquals(0, grid.leadingBlanks)
        assertEquals(4, grid.rows)
        assertEquals(4 * 7, grid.cells().size)
    }

    @Test
    fun `周日起始的月份需要六行`() {
        // 2026-11-01 是周日，周一开头因此留 6 格，加 30 天成 6 行。
        val grid = MonthGrid(YearMonth.of(2026, 11))

        assertEquals(6, grid.leadingBlanks)
        assertEquals(6, grid.rows)
        assertEquals(42, grid.cells().size)
        assertEquals(LocalDate.of(2026, 11, 30), grid.cells().last { it != null })
    }

    @Test
    fun `周六起始的 31 天月份需要六行`() {
        // 2027-05-01 是周六，留 5 格，加 31 天成 6 行。
        val grid = MonthGrid(YearMonth.of(2027, 5))

        assertEquals(5, grid.leadingBlanks)
        assertEquals(31, grid.daysInMonth)
        assertEquals(6, grid.rows)
        assertEquals(42, grid.cells().size)
        assertEquals(LocalDate.of(2027, 5, 31), grid.cells().last { it != null })
    }

    @Test
    fun `越界行列抛出异常`() {
        val grid = MonthGrid(YearMonth.of(2026, 12))

        assertThrows(IllegalArgumentException::class.java) { grid.dateAt(-1, 0) }
        assertThrows(IllegalArgumentException::class.java) { grid.dateAt(grid.rows, 0) }
        assertThrows(IllegalArgumentException::class.java) { grid.dateAt(0, 7) }
    }

    @Test
    fun `整周显示跨年实录且持续中的色带不越过今天`() {
        val grid = MonthGrid(YearMonth.of(2026, 12))
        val first = LocalDate.of(2026, 11, 30)
        val last = LocalDate.of(2027, 1, 3)
        val periods = listOf(
            BleedingPeriod("past", first.minusDays(3), first),
            BleedingPeriod("current", last.minusDays(3)),
        )
        assertEquals(first, grid.firstVisibleDate)
        assertEquals(setOf(first, last.minusDays(3), last.minusDays(2)),
            grid.bleedingDates(periods, last.minusDays(2)))
        assertEquals(setOf(first, last.minusDays(3), last.minusDays(2), last.minusDays(1), last),
            grid.bleedingDates(periods, last.plusDays(1)))
    }

    @Test
    fun `留白格没有日期`() {
        val grid = MonthGrid(YearMonth.of(2026, 12))

        assertNull(grid.dateAt(0, 0))
        assertEquals(LocalDate.of(2026, 12, 1), grid.dateAt(0, 1))
        // 12 月共 32 格（1 留白 + 31 天），最后 3 格为下月留白。
        assertNull(grid.dateAt(4, 4))
    }
}
