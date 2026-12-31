package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusReminderTest {
    private val clock = MutableClock(Instant.parse("2026-12-31T23:59:30Z"), ZoneOffset.UTC)
    private val timer = FakeMonotonicTimer(1_000_000_005L)
    private val store = FakeFocusStore()
    private val alarms = Recorder()
    private val focus = FocusService(clock, store, timer, alarms)

    @Test
    fun checkpointAndProcessDeathPreserveDeadlineAcrossMidnight() = runBlocking {
        val start = (focus.start(60) as WriteResult.Ok).value
        val expected = requireNotNull(alarms.pending)
        assertEquals(61_000_000_005L, expected.elapsedNanos)
        timer.advanceMillis(20_750)
        focus.flush()
        assertEquals(expected, store.sessions.value.single().deadline())
        timer.advanceMillis(15_250)
        clock.advanceSeconds(36)
        val restored = FocusService(clock, FakeFocusStore(store.sessions.value), timer, alarms)
        restored.awaitLoaded()
        assertEquals(36, restored.todaySummary().running?.elapsedSeconds)
        assertEquals(expected, alarms.pending)
        timer.advanceSeconds(30)
        clock.advanceSeconds(30)
        repeat(2) { assertTrue(restored.reconcile(expected)) }
        assertNull(alarms.pending)
        assertEquals(1, alarms.posts)
        assertEquals(0, restored.todaySummary().sessionCount)
        assertEquals(start.startedAt.plusSeconds(60), restored.sessionsOn(start.date).single().endedAt)
        assertEquals(60, restored.todaySummary().carryOver?.activeSeconds)
    }

    @Test
    fun clockAndZoneChangesDoNotShiftQuickStart() = runBlocking {
        focus.start(FocusPreset.QUICK_START_SECONDS)
        val deadline = requireNotNull(alarms.pending)
        timer.advanceSeconds(15)
        val changed = MutableClock(clock.now().minusSeconds(7200), ZoneOffset.ofHours(-8))
        val restored = FocusService(changed, store, timer, alarms)
        restored.reconcile()
        assertEquals(15, restored.todaySummary().running?.elapsedSeconds)
        assertEquals(deadline, alarms.pending)
        changed.advanceSeconds(86400)
        restored.reconcile(deadline)
        assertEquals(0, alarms.posts)
        assertEquals(deadline, alarms.pending)
    }

    @Test
    fun untrustedBootOrAnchorPausesEvenWhenNewUptimeIsLonger() = runBlocking {
        focus.start(60)
        timer.advanceSeconds(10)
        focus.flush()
        val saved = store.sessions.value.single()
        for (other in listOf(
            FakeMonotonicTimer(100_000_000_000L, boot = 2),
            FakeMonotonicTimer(100_000_000_000L, boot = null),
            FakeMonotonicTimer(0),
        )) {
            val disk = FakeFocusStore(listOf(saved))
            val restored = FocusService(clock, disk, other, alarms)
            restored.reconcile(requireNotNull(saved.deadline()))
            assertTrue(disk.sessions.value.single().paused)
            assertNull(disk.sessions.value.single().runningSinceNanos)
            assertNull(alarms.pending)
            other.advanceSeconds(500)
            assertEquals(10, restored.todaySummary().running?.elapsedSeconds)
        }
        val legacy = FakeFocusStore(listOf(saved.copy(bootCount = null, runningSinceNanos = null)))
        assertEquals(RunningState.PAUSED, FocusService(clock, legacy, timer, alarms).todaySummary().running?.state)
        assertEquals(0, alarms.posts)
    }

    @Test
    fun pausedAndStaleBroadcastsCannotSettleResumedSession() = runBlocking {
        focus.start(60)
        val old = requireNotNull(alarms.pending)
        timer.advanceSeconds(15)
        focus.pause()
        assertNull(alarms.pending)
        timer.advanceSeconds(120)
        val restored = FocusService(clock, store, timer, alarms)
        restored.reconcile(old)
        assertEquals(RunningState.PAUSED, restored.todaySummary().running?.state)
        restored.resume()
        val next = requireNotNull(alarms.pending)
        assertEquals(timer.nowNanos() + 45_000_000_000L, next.elapsedNanos)
        timer.advanceSeconds(45)
        restored.reconcile(old)
        assertEquals(0, alarms.posts)
        restored.reconcile(next)
        assertEquals(1, alarms.posts)
    }

    @Test
    fun foregroundAndBroadcastRaceWithRetryAndColdRestart() = runBlocking {
        focus.start(7)
        val expected = requireNotNull(alarms.pending)
        timer.advanceSeconds(8)
        val cold = FocusService(clock, store, timer, alarms)
        List(12) { i ->
            launch(Dispatchers.Default) {
                if (i % 2 == 0) cold.flush() else cold.reconcile(expected)
            }
        }.joinAll()
        cold.finish(expected.sessionId)
        val reopened = FocusService(clock, store, timer, alarms)
        reopened.reconcile(expected)
        assertEquals(1, alarms.posts)
        assertEquals(WriteResult.Ok(store.sessions.value.single()), reopened.finish(expected.sessionId))
        assertEquals(1, reopened.todaySummary().sessionCount)
        assertEquals(7, reopened.todaySummary().totalSeconds)
        assertNull(store.sessions.value.single().runningSinceNanos)
    }

    @Test
    fun earlyFinishCancelFreeAndClearAreSilent() = runBlocking {
        focus.start(30)
        val cancelled = requireNotNull(alarms.pending)
        focus.cancel()
        assertNull(alarms.pending)
        focus.start(30)
        timer.advanceSeconds(3)
        focus.finish()
        assertNull(alarms.pending)
        focus.startFree()
        assertNull(alarms.pending)
        timer.advanceSeconds(100)
        focus.finish()
        assertEquals(103, focus.todaySummary().totalSeconds)
        focus.start(20)
        val fresh = requireNotNull(alarms.pending)
        timer.advanceSeconds(30)
        FocusService(clock, store, timer, alarms).reconcile(cancelled)
        assertEquals(fresh, alarms.pending)
        focus.whileClearingData {
            focus.reconcile(fresh)
            focus.onDataCleared()
        }
        focus.reconcile(fresh)
        assertTrue(store.sessions.value.isEmpty())
        assertNull(alarms.pending)
        assertEquals(1, alarms.clears)
        assertEquals(0, alarms.posts)
    }

    private class Recorder : FocusReminder {
        var pending: FocusDeadline? = null
        var posts = 0
        var clears = 0
        override fun replace(deadline: FocusDeadline?) { pending = deadline }
        override fun post() { posts++ }
        override fun clear() { pending = null; clears++ }
    }
}
