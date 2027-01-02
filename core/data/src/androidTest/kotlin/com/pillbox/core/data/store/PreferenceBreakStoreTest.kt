package com.pillbox.core.data.store

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.focus.BreakPhase
import com.pillbox.core.model.focus.BreakService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import java.time.Instant
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreferenceBreakStoreTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("test.focus_break_114", Context.MODE_PRIVATE)
    private val timer = FakeMonotonicTimer()
    private val source = FocusSession(
        id = "sample",
        date = LocalDate.of(2026, 12, 31),
        startedAt = Instant.parse("2026-12-31T23:58:30Z"),
        offsetMinutes = 0,
        endedAt = Instant.parse("2026-12-31T23:59:30Z"),
        activeSeconds = 60,
        status = FocusStatus.COMPLETED,
        targetSeconds = 60,
    )

    @Before @After fun reset() {
        assertTrue(prefs.edit().clear().commit())
    }

    private fun reopen(boot: Int = 5) = BreakService(PreferenceBreakStore(prefs), timer, boot)

    @Test fun reopenPreservesDeadlineAcrossProcessAndCheckpointAcrossReboot() {
        val first = reopen()
        assertTrue(first.offer(source))
        assertTrue(first.start(source.id, 5))
        timer.advanceMillis(12_750)
        first.flush()
        timer.advanceSeconds(20)
        val restored = reopen()
        assertEquals(268, restored.state.value?.remainingSeconds)
        assertEquals(first.state.value?.deadlineNanos, restored.state.value?.deadlineNanos)
        val rebooted = reopen(6)
        assertEquals(288, rebooted.state.value?.remainingSeconds)
        assertEquals(BreakPhase.PAUSED, rebooted.state.value?.phase)
        assertNull(rebooted.state.value?.deadlineNanos)
        assertTrue(rebooted.resume(source.id))
        timer.advanceMillis(287_250)
        rebooted.tick()
        val done = reopen(6)
        assertEquals(BreakPhase.COMPLETED, done.state.value?.phase)
        assertTrue(done.dismiss(source.id))
        val closed = reopen(6)
        assertTrue(closed.offer(source))
        assertNull(closed.state.value)
        closed.onDataCleared()
        assertTrue(prefs.all.isEmpty())
    }

    @Test fun badDataDoesNotRestoreAnAlarmAndCanBeReplaced() {
        val service = reopen()
        assertTrue(service.offer(source))
        assertTrue(service.start(source.id, 15))
        assertTrue(prefs.edit().putInt("version", 2).commit())
        assertNull(reopen().state.value)
        assertTrue(prefs.edit().putInt("version", 1).putString("phase", "UNKNOWN").commit())
        assertNull(reopen().state.value)
        assertTrue(prefs.edit().putBoolean("phase", true).commit())
        assertNull(reopen().state.value)
        assertTrue(prefs.edit().putString("phase", "RUNNING").remove("deadline").commit())
        assertNull(reopen().state.value)
        assertTrue(reopen().offer(source))
        assertEquals(BreakPhase.CHOICE, reopen().state.value?.phase)
    }
}
