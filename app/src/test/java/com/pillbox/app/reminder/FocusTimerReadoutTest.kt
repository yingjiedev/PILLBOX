package com.pillbox.app.reminder

import com.pillbox.core.model.focus.RunningSession
import com.pillbox.core.model.focus.RunningState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusTimerReadoutTest {
    private val active = RunningSession(
        "timer", java.time.LocalDate.of(2027, 1, 25), Instant.EPOCH, 390, RunningState.RUNNING, 1500,
    )

    @Test
    fun countdownUsesOriginalMonotonicDeadlineAndNeverExtendsExpiredSessions() {
        val live = requireNotNull(FocusTimerReadout.of(active, 100_000L, 1_210_000_000_000L))
        assertTrue(live.countdown)
        assertFalse(live.paused)
        assertEquals("18:30", live.fixedText)
        assertEquals(1_110_000L, live.millis)
        assertEquals(1_210_000L, live.base)
        assertEquals(0.26f, requireNotNull(live.fraction), .001f)
        assertEquals("暂停", live.action)
        val nearlyDone = requireNotNull(FocusTimerReadout.of(active, 100_000L, 100_000_000_001L))
        assertEquals(1L, nearlyDone.millis)
        assertNull(FocusTimerReadout.of(active, 100_000L, 100_000_000_000L))
        assertNull(FocusTimerReadout.of(active.copy(elapsedSeconds = 1500), 100_000L))
        assertNull(FocusTimerReadout.of(active.copy(id = ""), 100_000L))
    }

    @Test
    fun pauseUsesFrozenDurationEvenIfAnOldDeadlineIsSupplied() {
        val paused = active.copy(state = RunningState.PAUSED)
        val first = requireNotNull(FocusTimerReadout.of(paused, 100_000L, 1L))
        val later = requireNotNull(FocusTimerReadout.of(paused, 2_000_000L))
        assertTrue(first.paused)
        assertEquals("18:30", first.fixedText)
        assertEquals(first.fixedText, later.fixedText)
        assertEquals("已暂停 · 剩余", first.label)
        assertEquals("继续", first.action)
    }

    @Test
    fun freeCountingPreservesPriorElapsedTimeAndSupportsLongSessions() {
        val free = active.copy(targetSeconds = null, elapsedSeconds = 3723)
        val readout = requireNotNull(FocusTimerReadout.of(free, 100_000L))
        assertFalse(readout.countdown)
        assertNull(readout.fraction)
        assertEquals(-3_623_000L, readout.base)
        assertEquals("1:02:03", readout.fixedText)
        val paused = requireNotNull(FocusTimerReadout.of(free.copy(state = RunningState.PAUSED), 0))
        assertEquals(readout.fixedText, paused.fixedText)
        assertEquals("已暂停 · 已用", paused.label)
    }
}
