package com.pillbox.core.model.focus

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 周统计的口径。
 *
 * 覆盖 Issue #12 的验收条件：周起始日、跨日会话的统计口径与无记录时的状态。
 */
class FocusWeekTest {

    private val zone: ZoneOffset = ZoneOffset.ofHours(8)

    /** 基准周从 2026-12-07（周一）开始。 */
    private val weekStart: LocalDate = LocalDate.of(2026, 12, 7)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        LocalDateTime.of(year, month, day, hour, minute).toInstant(zone)

    private fun completed(
        id: String,
        date: LocalDate,
        startedAt: Instant,
        activeSeconds: Int,
    ) = FocusSession(
        id = id,
        date = date,
        startedAt = startedAt,
        offsetMinutes = 480,
        endedAt = startedAt.plusSeconds(activeSeconds.toLong()),
        activeSeconds = activeSeconds,
        status = FocusStatus.COMPLETED,
    )

    @Test
    fun `周起始日为周一`() {
        assertEquals(weekStart, FocusWeek.startOf(LocalDate.of(2026, 12, 7)))
        // 周中与周末都回到同一个周一。
        assertEquals(weekStart, FocusWeek.startOf(LocalDate.of(2026, 12, 10)))
        assertEquals(weekStart, FocusWeek.startOf(LocalDate.of(2026, 12, 13)))
        // 上一周的周日归上一周，不提前滚到下一周。
        assertEquals(
            LocalDate.of(2026, 11, 30),
            FocusWeek.startOf(LocalDate.of(2026, 12, 6)),
        )
        assertEquals(LocalDate.of(2026, 12, 13), FocusWeek.endOf(weekStart))
    }

    @Test
    fun `周统计累计本周已完成会话的时长与段数`() {
        val sessions = listOf(
            completed("f_1", weekStart, at(2026, 12, 7, 9, 0), 25 * 60),
            completed("f_2", weekStart, at(2026, 12, 7, 14, 0), 50 * 60),
            completed("f_3", LocalDate.of(2026, 12, 9), at(2026, 12, 9, 10, 0), 15 * 60),
        )

        val summary = FocusWeeklyStats.summarize(sessions, weekStart)

        assertEquals(weekStart, summary.weekStart)
        assertEquals(LocalDate.of(2026, 12, 13), summary.weekEnd)
        assertEquals(90 * 60, summary.totalSeconds)
        assertEquals(3, summary.sessionCount)
        assertTrue(!summary.isEmpty)
        // 一周七天都在，顺序为周一到周日。
        assertEquals(7, summary.days.size)
        assertEquals(weekStart, summary.days.first().date)
        assertEquals(LocalDate.of(2026, 12, 13), summary.days.last().date)
        assertEquals(75 * 60, summary.statOn(weekStart)?.totalSeconds)
        assertEquals(2, summary.statOn(weekStart)?.sessionCount)
    }

    @Test
    fun `已取消与进行中的会话不计入周统计`() {
        val cancelled = completed(
            id = "f_c",
            date = weekStart,
            startedAt = at(2026, 12, 7, 9, 0),
            activeSeconds = 20 * 60,
        ).copy(status = FocusStatus.CANCELLED)
        val running = FocusSession(
            id = "f_r",
            date = weekStart,
            startedAt = at(2026, 12, 7, 20, 0),
            offsetMinutes = 480,
            activeSeconds = 10 * 60,
            status = FocusStatus.RUNNING,
        )

        val summary = FocusWeeklyStats.summarize(listOf(cancelled, running), weekStart)

        assertEquals(0, summary.totalSeconds)
        assertEquals(0, summary.sessionCount)
        assertTrue(summary.isEmpty)
    }

    @Test
    fun `跨午夜会话整段计入开始日不在周界拆分`() {
        // 周日 23:40 开始，跨到周一 00:20 结束：整段计入上一周。
        val sunday = LocalDate.of(2026, 12, 13)
        val crossMidnight = completed(
            id = "f_mid",
            date = sunday,
            startedAt = at(2026, 12, 13, 23, 40),
            activeSeconds = 40 * 60,
        )

        val lastWeek = FocusWeeklyStats.summarize(listOf(crossMidnight), sunday)
        assertEquals(40 * 60, lastWeek.totalSeconds)
        assertEquals(1, lastWeek.sessionCount)

        // 下一周不包含它：归属只看开始日。
        val nextWeek = FocusWeeklyStats.summarize(listOf(crossMidnight), LocalDate.of(2026, 12, 14))
        assertEquals(0, nextWeek.totalSeconds)
        assertEquals(0, nextWeek.sessionCount)
    }

    @Test
    fun `无记录时合计为零且标记为无记录`() {
        val summary = FocusWeeklyStats.summarize(emptyList(), weekStart)

        assertEquals(0, summary.totalSeconds)
        assertEquals(0, summary.sessionCount)
        assertTrue(summary.isEmpty)
        // 七天仍然齐备，界面可以画出完整的一周。
        assertEquals(7, summary.days.size)
        assertTrue(summary.days.all { it.totalSeconds == 0 && it.sessionCount == 0 })
    }

    @Test
    fun `跨月与跨年的周各自独立统计`() {
        // 2026-12-28（周一）起的一周跨到 2027-01-03。
        val lastWeekOfYear = LocalDate.of(2026, 12, 28)
        val sessions = listOf(
            completed("f_dec", lastWeekOfYear, at(2026, 12, 28, 9, 0), 30 * 60),
            completed("f_jan", LocalDate.of(2027, 1, 2), at(2027, 1, 2, 9, 0), 45 * 60),
        )

        val week = FocusWeeklyStats.summarize(sessions, lastWeekOfYear)
        assertEquals(75 * 60, week.totalSeconds)
        assertEquals(LocalDate.of(2027, 1, 3), week.weekEnd)
        assertEquals(30 * 60, week.statOn(LocalDate.of(2026, 12, 28))?.totalSeconds)
        assertEquals(45 * 60, week.statOn(LocalDate.of(2027, 1, 2))?.totalSeconds)

        // 前一周不含这些记录。
        val previous = FocusWeeklyStats.summarize(sessions, LocalDate.of(2026, 12, 21))
        assertEquals(0, previous.totalSeconds)
    }

    @Test
    fun `闰日所在周独立成一周`() {
        // 2028-02-28（周一）起的一周含 2028-02-29。
        val leapWeek = LocalDate.of(2028, 2, 28)
        val leapDay = completed(
            id = "f_leap",
            date = LocalDate.of(2028, 2, 29),
            startedAt = at(2028, 2, 29, 9, 0),
            activeSeconds = 20 * 60,
        )

        val summary = FocusWeeklyStats.summarize(listOf(leapDay), leapWeek)
        assertEquals(20 * 60, summary.totalSeconds)
        assertEquals(20 * 60, summary.statOn(LocalDate.of(2028, 2, 29))?.totalSeconds)
        assertEquals(LocalDate.of(2028, 3, 5), summary.weekEnd)
    }
}
