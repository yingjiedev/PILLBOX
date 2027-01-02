package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BreakServiceTest {
    private val clock = MutableClock(Instant.parse("2026-12-31T23:58:30Z"), ZoneOffset.UTC)
    private val timer = FakeMonotonicTimer()
    private val history = FakeFocusStore()
    private val disk = InMemoryBreakStore()
    private val posted = mutableListOf<String>()
    private var alarm: Pair<String, Long>? = null
    private val alerts = object : BreakAlerts {
        override fun schedule(focusId: String, deadlineNanos: Long) { alarm = focusId to deadlineNanos }
        override fun cancel() { alarm = null }
        override fun notifyCompletion(focusId: String) { posted += focusId }
    }
    private val breaks = BreakService(disk, timer, 4, alerts)
    private val focus = FocusService(clock, history, timer, bootCount = 4, breaks = breaks)

    private fun advance(seconds: Long) {
        timer.advanceSeconds(seconds)
        clock.advanceSeconds(seconds)
    }

    private fun finishCountdown(): FocusSession {
        val running = (focus.start(60) as WriteResult.Ok).value
        advance(60)
        focus.flush()
        val completed = (focus.finish(running.id) as WriteResult.Ok).value
        assertEquals(BreakState(completed.id, 60, BreakPhase.CHOICE), breaks.state.value)
        return completed
    }

    @Test fun onlyNaturalCountdownCompletionOffersOnceAndSkipSurvivesRestart() {
        focus.startFree()
        advance(2)
        focus.finish()
        focus.start(60)
        advance(7)
        focus.finish()
        focus.start(60)
        focus.cancel()
        focus.addManual("manual", clock.today(), 25)
        assertNull(breaks.state.value)
        assertTrue(history.sessions.value.none { breaks.offer(it) })
        val completed = finishCountdown()
        assertFalse(breaks.start(completed.id, 10))
        assertTrue(breaks.skip(completed.id))
        assertTrue(breaks.skip(completed.id))
        assertFalse(breaks.start(completed.id, 5))
        val reopened = BreakService(disk, timer, 4, alerts)
        reopened.offer(completed)
        assertNull(reopened.state.value)
        assertNull(alarm)
        assertTrue(posted.isEmpty())
    }

    @Test fun foregroundAndLateBroadcastCompleteOnceAcrossNewYearWithoutAddingFocusTime() = runTest {
        backgroundScope.launch { focus.runForegroundTimer() }
        runCurrent()
        val started = (focus.start(60) as WriteResult.Ok).value
        runCurrent()
        advance(60)
        advanceTimeBy(1_000)
        runCurrent()
        val saved = history.sessions.value
        assertEquals(BreakPhase.CHOICE, breaks.state.value?.phase)
        assertTrue(breaks.start(started.id, 5))
        runCurrent()
        val deadline = requireNotNull(alarm).second
        advance(61)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(239, breaks.state.value?.remainingSeconds)
        assertTrue(breaks.start(started.id, 5))
        assertEquals(deadline, alarm?.second)
        assertEquals(WriteResult.Error(WriteResult.Reason.SESSION_RUNNING), focus.startFree())
        advance(241)
        advanceTimeBy(1_000)
        runCurrent()
        repeat(2) {
            breaks.onAlarm(started.id, deadline)
            focus.flush()
            focus.refreshAlert()
        }
        assertEquals(BreakPhase.COMPLETED, breaks.state.value?.phase)
        assertEquals(0, breaks.state.value?.remainingSeconds)
        assertEquals(listOf(started.id), posted)
        assertNull(alarm)
        assertEquals(saved, history.sessions.value)
        assertEquals(60, focus.monthSummary(YearMonth.of(2026, 12)).totalSeconds)
        assertEquals(0, focus.monthSummary(YearMonth.of(2027, 1)).totalSeconds)
        assertEquals(0, focus.todaySummary().sessionCount)
        assertEquals(60, focus.weekSummary(started.date).totalSeconds)
        assertTrue(breaks.dismiss(started.id))
        assertNull(breaks.state.value)
    }

    @Test fun pauseResumeRetainsFractionalSecondsAndRejectsAnEarlierAlarm() {
        val id = finishCountdown().id
        assertTrue(breaks.start(id, 15))
        val first = requireNotNull(alarm)
        timer.advanceMillis(750)
        assertTrue(breaks.pause(id))
        assertTrue(breaks.pause(id))
        assertEquals(900, breaks.state.value?.remainingSeconds)
        assertNull(alarm)
        advance(1200)
        breaks.onAlarm(id, first.second)
        assertEquals(BreakPhase.PAUSED, breaks.state.value?.phase)
        assertEquals(WriteResult.Error(WriteResult.Reason.SESSION_RUNNING), focus.start(60))
        assertTrue(breaks.resume(id))
        val second = requireNotNull(alarm)
        assertTrue(breaks.resume(id))
        timer.advanceMillis(250)
        breaks.tick()
        assertEquals(899, breaks.state.value?.remainingSeconds)
        advance(899)
        breaks.onAlarm(id, first.second)
        breaks.onAlarm("stale", second.second)
        assertTrue(posted.isEmpty())
        breaks.onAlarm(id, second.second)
        assertEquals(listOf(id), posted)
        assertTrue(focus.startFree() is WriteResult.Ok)
        assertNull(breaks.state.value)
    }

    @Test fun sameBootRecoveryUsesElapsedTimeDespiteClockRollbackAndDoesNotRepost() = runTest {
        val id = finishCountdown().id
        breaks.start(id, 5)
        val deadline = requireNotNull(alarm).second
        advance(45)
        focus.flush()
        timer.advanceSeconds(80)
        clock.advanceSeconds(-86_400)
        val restored = BreakService(disk, timer, 4, alerts)
        FocusService(clock, history, timer, 4, breaks = restored).awaitLoaded()
        assertEquals(175, restored.state.value?.remainingSeconds)
        assertEquals(deadline, alarm?.second)
        timer.advanceSeconds(200)
        val due = BreakService(disk, timer, 4, alerts)
        FocusService(clock, history, timer, 4, breaks = due).awaitLoaded()
        assertEquals(BreakPhase.COMPLETED, due.state.value?.phase)
        val next = BreakService(disk, timer, 4, alerts)
        FocusService(clock, history, timer, 4, breaks = next).awaitLoaded()
        next.onAlarm(id, deadline)
        assertEquals(listOf(id), posted)
        assertTrue(next.dismiss(id))
        assertNull(next.state.value)
    }

    @Test fun unknownOrChangedBootPausesAtCheckpointAndCancelledBreakNeverReappears() {
        val id = finishCountdown().id
        breaks.start(id, 15)
        val deadline = requireNotNull(alarm).second
        advance(111)
        breaks.tick()
        val snapshot = disk.load()
        val freshTimer = FakeMonotonicTimer()
        for (boot in listOf(5, null, 4)) {
            val saved = InMemoryBreakStore(snapshot)
            val restored = BreakService(saved, freshTimer, boot, alerts)
            assertEquals(BreakPhase.PAUSED, restored.state.value?.phase)
            assertEquals(789, restored.state.value?.remainingSeconds)
            restored.onAlarm(id, deadline)
            assertNull(alarm)
            restored.resume(id)
            assertTrue(restored.cancel(id))
            assertTrue(restored.cancel(id))
            assertNull(alarm)
            assertNull(BreakService(saved, freshTimer, boot, alerts).state.value)
        }
        assertTrue(posted.isEmpty())
    }

    @Test fun sourceDeletionAndResetCannotLeaveGhostBreaks() = runTest {
        val first = finishCountdown()
        breaks.start(first.id, 5)
        val stale = requireNotNull(alarm)
        val orphaned = InMemoryBreakStore(disk.load())
        focus.deleteSession(first.id)
        assertNull(breaks.state.value)
        assertNull(alarm)
        val next = finishCountdown()
        breaks.start(next.id, 5)
        assertFalse(breaks.cancel(first.id))
        assertEquals(next.id, breaks.state.value?.focusId)
        focus.onDataCleared()
        assertNull(breaks.state.value)
        assertNull(disk.load())
        advance(600)
        val rest = BreakService(orphaned, timer, 4, alerts)
        FocusService(clock, history, timer, 4, breaks = rest).awaitLoaded()
        rest.onAlarm(stale.first, stale.second)
        assertNull(rest.state.value)
        assertNull(orphaned.load())
        assertTrue(posted.isEmpty())
    }

    @Test fun unavailableHistorySuppressesAlarmAndOrphanedProgressCanBeSafelyDropped() = runTest {
        val source = finishCountdown()
        breaks.start(source.id, 5)
        val deadline = requireNotNull(alarm).second
        advance(300)
        val stale = BreakService(disk, timer, 4, alerts)
        val loading = FocusService(clock, FakeFocusStore(isLoaded = false), timer, 4, breaks = stale)
        loading.awaitLoaded()
        loading.onBreakAlarm(source.id, deadline)
        loading.flush()
        assertEquals(BreakPhase.RUNNING, stale.state.value?.phase)
        assertTrue(posted.isEmpty())
        val failure = object : BreakStore by disk {
            override fun save(record: BreakRecord?) = false
        }
        val orphan = BreakService(failure, timer, 4, alerts)
        val emptyHistory = FocusService(clock, FakeFocusStore(), timer, 4, breaks = orphan)
        emptyHistory.awaitLoaded()
        emptyHistory.onBreakAlarm(source.id, deadline)
        assertNull(orphan.state.value)
        assertTrue(orphan.saveFailed.value)
        assertNull(alarm)
        assertTrue(posted.isEmpty())
    }

    @Test fun failedChoiceSaveDoesNotLoseTheOptionOrRequireAnotherFocusCompletion() {
        val source = finishCountdown()
        val fresh = InMemoryBreakStore()
        var accept = false
        val flaky = object : BreakStore by fresh {
            override fun save(record: BreakRecord?) = accept && fresh.save(record)
        }
        val rest = BreakService(flaky, timer, 4, alerts)
        assertFalse(rest.offer(source))
        assertEquals(BreakPhase.CHOICE, rest.state.value?.phase)
        assertTrue(rest.saveFailed.value)
        assertFalse(rest.start(source.id, 15))
        assertNull(alarm)
        accept = true
        assertTrue(rest.start(source.id, 15))
        assertFalse(rest.saveFailed.value)
        assertEquals(BreakPhase.RUNNING, fresh.load()?.phase)
        assertEquals(source.id, alarm?.first)
        assertEquals(1, history.sessions.value.size)
    }

    @Test fun failedSaveDoesNotStartOrAnnounceBeforeCommitAndRetryIsIdempotent() {
        val completed = finishCountdown()
        var accept = false
        val failing = object : BreakStore by disk {
            override fun save(record: BreakRecord?): Boolean = accept && disk.save(record)
        }
        val rest = BreakService(failing, timer, 4, alerts)
        assertFalse(rest.start(completed.id, 5))
        assertNull(alarm)
        assertEquals(BreakPhase.CHOICE, rest.state.value?.phase)
        accept = true
        assertTrue(rest.start(completed.id, 5))
        advance(300)
        accept = false
        rest.tick()
        assertTrue(rest.saveFailed.value)
        assertTrue(posted.isEmpty())
        accept = true
        repeat(2) { rest.tick() }
        assertFalse(rest.saveFailed.value)
        assertEquals(listOf(completed.id), posted)
    }
}
