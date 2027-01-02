package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusGoalTest {
    private val clock = MutableClock(Instant.parse("2026-12-31T15:59:30Z"), ZoneOffset.ofHours(8))
    private val timer = FakeMonotonicTimer()
    private val focus = FocusService(clock, FakeFocusStore(), timer)
    private val goal = FocusGoal(90)

    @Test
    fun absentGoalIsOffAndUnsupportedStepsAreRejected() {
        assertFalse(FocusGoal().enabled)
        for (minutes in listOf(-5, 1, 6, 1441, 1445, Int.MAX_VALUE)) {
            assertFalse(FocusGoal.isValid(minutes))
            assertTrue(runCatching { FocusGoal(minutes) }.isFailure)
        }
        assertTrue(FocusGoal(5).enabled)
        assertTrue(FocusGoal(1440).enabled)
        focus.addManual("one", clock.today(), 75)
        val off = FocusGoal().progress(focus.todaySummary())
        assertEquals("今日 75 分钟", off.dailyLabel)
        assertEquals("未设置每日目标", off.statusLabel)
        assertFalse(off.reached)
        assertEquals(0, off.percent)
        assertEquals(0, off.extraSeconds)
    }

    @Test
    fun countsCompletedSecondsOnlyAndNeverRoundsUpToTheTarget() {
        val before = goal.progress(FocusTodaySummary(5399, 1, null))
        assertFalse(before.reached)
        assertEquals(99, before.percent)
        assertEquals("还差 1 秒", before.statusLabel)
        assertEquals("今日 89 分 59 秒 / 90 分钟", before.dailyLabel)
        val exact = goal.progress(FocusTodaySummary(5400, 2, null))
        assertTrue(exact.reached)
        assertEquals("今日目标已完成", exact.statusLabel)
        val over = goal.progress(FocusTodaySummary(5401, 3, null))
        assertEquals("已超出目标 1 秒", over.statusLabel)
        assertEquals(100, over.percent)
        assertEquals(1f, over.fraction, 0f)
        assertEquals(5401, over.totalSeconds)
        assertEquals(100, goal.progress(FocusTodaySummary(Int.MAX_VALUE, 1, null)).percent)
    }

    @Test
    fun manualRetryCorrectionMoveAndDeletionRecalculateWithoutASecondCounter() {
        val today = clock.today()
        fun progress() = goal.progress(focus.todaySummary())
        repeat(2) { focus.addManual("a", today, 75) }
        assertEquals(83, progress().percent)
        assertEquals("今日 75 / 90 分钟", progress().dailyLabel)
        assertEquals("还差 15 分钟", progress().statusLabel)
        focus.addManual("b", today, 20)
        assertEquals(300, progress().extraSeconds)
        focus.updateSession(FocusSessionEdit("b", today, 15 * 60))
        assertTrue(progress().reached)
        assertEquals(0, progress().extraSeconds)
        focus.updateSession(FocusSessionEdit("b", today.minusDays(1), 15 * 60))
        assertEquals(4500, progress().totalSeconds)
        repeat(2) { focus.deleteSession("a") }
        assertEquals(0, progress().percent)
        assertEquals(5400, progress().remainingSeconds)
    }

    @Test
    fun reopeningAcrossTimeZonesKeepsRecordedDatesAndUsesTheNewLocalDay() {
        val store = FakeFocusStore()
        val home = FocusService(clock, store, timer)
        val recordedDay = clock.today()
        home.addManual("local", recordedDay, 45)
        val destination = MutableClock(clock.now(), ZoneOffset.ofHours(9))
        assertEquals(recordedDay.plusDays(1), destination.today())
        val abroad = FocusService(destination, store, timer)
        assertEquals(0, goal.progress(abroad.todaySummary()).percent)
        assertEquals(1, abroad.sessionsOn(recordedDay).size)
        abroad.addManual("next", destination.today(), 90)
        assertTrue(goal.progress(abroad.todaySummary()).reached)
        assertEquals(50, goal.progress(FocusService(clock, store, timer).todaySummary()).percent)
    }

    @Test
    fun midnightKeepsTheGoalAndAttributesTheFinishedSessionToItsStartDate() {
        val first = clock.today()
        focus.addManual("year-end", first, 90)
        val started = (focus.start(60) as WriteResult.Ok).value
        timer.advanceSeconds(25)
        clock.advanceSeconds(25)
        focus.pause(started.id)
        assertEquals(5400, goal.progress(focus.todaySummary()).totalSeconds)
        clock.advanceSeconds(10)
        assertEquals(first.plusDays(1), clock.today())
        assertEquals("今日 0 / 90 分钟", goal.progress(focus.todaySummary()).dailyLabel)
        focus.resume(started.id)
        timer.advanceSeconds(35)
        clock.advanceSeconds(35)
        repeat(2) { focus.finish(started.id) }
        assertEquals(0, goal.progress(focus.todaySummary()).totalSeconds)
        assertEquals(5460, focus.weekSummary(first).statOn(first)?.totalSeconds)
        focus.startFree()
        timer.advanceSeconds(60)
        focus.cancel()
        assertEquals(0, goal.progress(focus.todaySummary()).totalSeconds)
    }
}
