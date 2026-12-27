package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusMonthTest {
    private val offset = ZoneOffset.ofHours(8)
    private val december = YearMonth.of(2026, 12)
    private val monday = december.atDay(7)
    private val clock = FixedClock(monday.atTime(17, 0).toInstant(offset), offset)

    @Test
    fun s7CountsThreeCompletedSessionsOnOneDayAndExcludesPausedTime() {
        val afternoon = completed(monday, 14, 0, 50 * 60)
        val sessions = listOf(
            completed(monday, 9, 30, 25 * 60),
            afternoon.copy(endedAt = afternoon.startedAt.plusSeconds(54L * 60)),
            completed(monday, 16, 0, 600).copy(status = FocusStatus.CANCELLED),
            completed(monday, 23, 40, 40 * 60),
        )
        val tuesday = FixedClock(monday.plusDays(1).atTime(0, 20).toInstant(offset), offset)
        val focus = FocusService(tuesday, FakeFocusStore(sessions))
        val month = focus.monthSummary(december)
        assertEquals(115 * 60, month.totalSeconds)
        assertEquals(3, month.sessionCount)
        assertEquals(1, month.activeDayCount)
        assertEquals(listOf(FocusDayStat(monday, 115 * 60, 3)), month.activeDays)
        assertEquals(focus.weekSummary(monday).totalSeconds, month.totalSeconds)
        assertEquals(0, focus.todaySummary().sessionCount)
    }

    @Test
    fun runningPausedAndCancelledLeaveMonthEmpty() {
        val timer = FakeMonotonicTimer()
        val focus = FocusService(clock, FakeFocusStore(), timer)
        focus.start(600)
        timer.advanceSeconds(120)
        focus.flush()
        assertTrue(focus.monthSummary(december).isEmpty)
        focus.pause()
        assertTrue(focus.monthSummary(december).isEmpty)
        focus.cancel()
        val empty = focus.monthSummary(december)
        assertTrue(empty.isEmpty)
        assertEquals(0, empty.activeDayCount)
        assertEquals(0, empty.totalSeconds)
        assertEquals(0, empty.sessionCount)
    }

    @Test
    fun shortSessionsAddUpAcrossDaysIncludingLeapDayAndKeepTheirSavedDatesAfterTravel() {
        val february = YearMonth.of(2024, 2)
        val leapDay = february.atEndOfMonth()
        val sessions = listOf(
            completed(leapDay, 23, 59, 45),
            completed(february.atDay(1), 0, 5, 29),
            completed(leapDay, 11, 0, 10),
            completed(leapDay.plusDays(1), 0, 3, 120),
        )
        val west = FixedClock(clock.now(), ZoneOffset.ofHours(-8))
        val focus = FocusService(west, FakeFocusStore(sessions))
        val month = focus.monthSummary(february)
        assertEquals(84, month.totalSeconds)
        assertEquals(3, month.sessionCount)
        assertEquals(2, month.activeDayCount)
        assertEquals(
            listOf(FocusDayStat(february.atDay(1), 29, 1), FocusDayStat(leapDay, 55, 2)),
            month.activeDays,
        )
        assertEquals(120, focus.monthSummary(february.plusMonths(1)).totalSeconds)
        assertTrue(focus.monthSummary(february.minusMonths(1)).isEmpty)
    }

    @Test
    fun crossingNewYearFinishesOnceAndDoesNotMixYearsOrSplitBetweenMonths() {
        val lastDay = december.atEndOfMonth()
        val clock = MutableClock(lastDay.atTime(23, 50).toInstant(offset), offset)
        val timer = FakeMonotonicTimer()
        val store = FakeFocusStore(listOf(completed(lastDay.minusYears(1), 9, 0, 300)))
        val focus = FocusService(clock, store, timer)
        focus.start(1800)
        clock.advanceSeconds(1800)
        timer.advanceSeconds(1800)
        val finished = focus.finish()
        assertTrue(finished is WriteResult.Ok)
        assertEquals(finished, focus.finish())
        assertEquals(1800, focus.monthSummary(december).totalSeconds)
        assertEquals(300, focus.monthSummary(december.minusYears(1)).totalSeconds)
        assertTrue(focus.monthSummary(december.plusMonths(1)).isEmpty)
        assertEquals(0, focus.todaySummary().totalSeconds)
        assertEquals(1800, focus.weekSummary(clock.today()).totalSeconds)
    }

    @Test
    fun correctionsDeletionAndClearAreVisibleOnReopenWithoutStaleTotals() {
        val first = completed(monday, 9, 0, 45)
        val second = completed(monday, 10, 0, 30)
        val store = FakeFocusStore(listOf(first, second))
        val focus = FocusService(clock, store)
        assertCurrent(focus, 75, 2)
        val november = december.minusMonths(1)
        val move = FocusSessionEdit(first.id, november.atEndOfMonth(), 45)
        repeat(2) { assertTrue(focus.updateSession(move) is WriteResult.Ok) }
        assertCurrent(focus, 30, 1)
        assertEquals(45, focus.monthSummary(november).totalSeconds)
        val edit = FocusSessionEdit(second.id, monday, 300)
        repeat(2) { assertTrue(focus.updateSession(edit) is WriteResult.Ok) }
        val reopened = FocusService(clock, store)
        assertCurrent(reopened, 300, 1)
        repeat(2) { assertEquals(WriteResult.Ok(Unit), reopened.deleteSession(second.id)) }
        assertCurrent(reopened, 0, 0)
        assertEquals(45, reopened.monthSummary(november).totalSeconds)
        reopened.onDataCleared()
        val cleared = FocusService(clock, store)
        assertCurrent(cleared, 0, 0)
        assertTrue(cleared.monthSummary(november).isEmpty)
        assertTrue(cleared.sessionDates().isEmpty())
    }

    private fun assertCurrent(focus: FocusService, seconds: Int, count: Int) {
        val day = focus.todaySummary()
        val week = focus.weekSummary(monday)
        val month = focus.monthSummary(december)
        assertEquals(seconds, day.totalSeconds)
        assertEquals(seconds, week.totalSeconds)
        assertEquals(seconds, month.totalSeconds)
        assertEquals(count, day.sessionCount)
        assertEquals(count, week.sessionCount)
        assertEquals(count, month.sessionCount)
        assertEquals(if (count == 0) 0 else 1, month.activeDayCount)
    }

    private fun completed(date: LocalDate, hour: Int, minute: Int, seconds: Int): FocusSession {
        val start = date.atTime(hour, minute).toInstant(offset)
        return FocusSession(
            id = "synthetic-$start",
            date = date,
            startedAt = start,
            offsetMinutes = 480,
            endedAt = start.plusSeconds(seconds.toLong()),
            activeSeconds = seconds,
            status = FocusStatus.COMPLETED,
        )
    }
}
