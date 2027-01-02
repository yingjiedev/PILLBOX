package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusAlertsTest {
    private val clock = MutableClock(Instant.parse("2028-02-29T23:59:30Z"), ZoneOffset.UTC)
    private val timer = FakeMonotonicTimer()
    private val store = FakeFocusStore()
    private val posted = mutableListOf<String>()
    private var scheduled: Pair<String, Long>? = null
    private val alerts = object : FocusAlerts {
        override fun schedule(sessionId: String, deadlineNanos: Long) { scheduled = sessionId to deadlineNanos }
        override fun cancel() { scheduled = null }
        override fun notifyCompletion(sessionId: String) { posted += sessionId }
        override fun reset() { cancel(); posted.clear() }
    }
    private fun reopen(boot: Int = 5) = FocusService(clock, store, timer, boot, alerts)
    private val focus = reopen()

    @Test
    fun sameBootRestoresDeadlineAndSettlesOnceAcrossMidnight() {
        focus.start(60)
        val (id, deadline) = requireNotNull(scheduled)
        val start = clock.today()
        timer.advanceSeconds(12)
        focus.flush()
        timer.advanceSeconds(24)
        val restored = reopen()
        assertEquals(36, restored.todaySummary().running?.elapsedSeconds)
        timer.advanceSeconds(30)
        clock.advanceSeconds(66)
        repeat(2) { restored.onAlarm(id, deadline) }
        restored.flush()
        reopen().refreshAlert()
        assertEquals(listOf(id), posted)
        assertNull(scheduled)
        val saved = store.sessions.value.single()
        assertEquals(60, saved.activeSeconds)
        assertEquals(start, saved.date)
        assertEquals(saved.startedAt.plusSeconds(60), saved.endedAt)
        assertNull(saved.deadlineNanos)
    }

    @Test
    fun staleBroadcastAfterResumeCannotSettleOrNotify() {
        focus.start(60)
        val (id, deadline) = requireNotNull(scheduled)
        timer.advanceSeconds(10)
        focus.pause()
        assertNull(scheduled)
        timer.advanceSeconds(60)
        focus.onAlarm(id, deadline)
        focus.resume()
        val next = requireNotNull(scheduled)
        assertEquals(120_000_000_000L, next.second)
        timer.advanceSeconds(51)
        clock.advanceSeconds(-3600)
        focus.onAlarm(id, deadline)
        assertTrue(posted.isEmpty())
        focus.flush()
        focus.onAlarm(id, next.second)
        assertEquals(listOf(id), posted)
    }

    @Test
    fun rebootPausesAtCheckpointAndClearInvalidatesAlarms() {
        focus.start(120)
        val (id, deadline) = requireNotNull(scheduled)
        timer.advanceSeconds(20)
        focus.flush()
        timer.advanceSeconds(300)
        val restarted = reopen(6)
        restarted.onAlarm(id, deadline)
        assertNull(scheduled)
        assertEquals(RunningState.PAUSED, restarted.todaySummary().running?.state)
        assertEquals(20, restarted.todaySummary().running?.elapsedSeconds)
        restarted.resume()
        val next = requireNotNull(scheduled)
        restarted.onDataCleared()
        timer.advanceSeconds(100)
        restarted.onAlarm(id, next.second)
        assertTrue(posted.isEmpty())
        assertNull(scheduled)
        assertTrue(store.sessions.value.isEmpty())
    }

    @Test
    fun platformResetFailureStillClearsSessionsAndInvalidatesOldAlarms() {
        val failing = object : FocusAlerts by alerts {
            override fun reset() = error("模拟通知清理失败")
        }
        val active = FocusService(clock, store, timer, 5, failing)
        active.start(60)
        val (id, deadline) = requireNotNull(scheduled)
        assertTrue(runCatching { active.onDataCleared() }.isFailure)
        timer.advanceSeconds(100)
        active.onAlarm(id, deadline)
        assertTrue(store.sessions.value.isEmpty())
        assertNull(active.todaySummary().running)
        assertTrue(posted.isEmpty())
    }

    @Test
    fun countUpEarlyFinishAndCancellationAreSilent() {
        focus.startFree()
        assertNull(scheduled)
        focus.finish()
        focus.start(60)
        focus.finish()
        assertNull(scheduled)
        focus.start(60)
        val (id, deadline) = requireNotNull(scheduled)
        focus.cancel()
        timer.advanceSeconds(60)
        focus.onAlarm(id, deadline)
        assertNull(scheduled)
        assertTrue(posted.isEmpty())
    }
}
