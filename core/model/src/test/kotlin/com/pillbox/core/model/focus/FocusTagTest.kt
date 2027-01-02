package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusTagTest {
    private val clock = MutableClock(Instant.parse("2026-12-31T23:59:30Z"), ZoneOffset.UTC)
    private val timer = FakeMonotonicTimer()
    private val store = FakeFocusStore()
    private val breaks = BreakService(timer = timer, bootCount = 3)
    private val service = FocusService(clock, store, timer, bootCount = 3, breaks = breaks)

    private fun advance(seconds: Long) {
        timer.advanceSeconds(seconds)
        clock.advanceSeconds(seconds)
    }

    @Test fun countdownKeepsOriginalTagAcrossRetriesPauseMidnightAndBreak() {
        val started = (service.start(60, "study") as WriteResult.Ok).value
        assertEquals("study", started.tagId)
        assertEquals(WriteResult.Ok(started), service.start(60, "other"))
        assertEquals(WriteResult.Ok(started), service.startFree(null))
        val edit = FocusSessionEdit(started.id, started.date, 60, tagId = "other", changeTag = true)
        assertEquals(WriteResult.Error(WriteResult.Reason.SESSION_RUNNING), service.updateSession(edit))
        advance(12)
        service.pause()
        advance(35)
        assertEquals("study", service.todaySummary().running?.tagId)
        service.resume()
        advance(48)
        service.flush()
        val done = store.sessions.value.single()
        assertEquals("study", done.tagId)
        assertEquals(started.date, done.date)
        assertEquals(FocusStatus.COMPLETED, done.status)
        assertEquals(BreakPhase.CHOICE, breaks.state.value?.phase)
        breaks.start(started.id, 5)
        advance(300)
        service.flush()
        assertEquals(BreakPhase.COMPLETED, breaks.state.value?.phase)
        assertEquals(listOf(done), store.sessions.value)
        assertEquals(60, service.monthSummary(YearMonth.of(2026, 12)).totalSeconds)
        assertEquals(0, service.todaySummary().totalSeconds)
    }

    @Test fun freeTimerCorrectionsPreserveTagUnlessExplicitlyReplacedOrCleared() {
        service.startFree("removed-id")
        advance(90)
        val done = (service.finish() as WriteResult.Ok).value
        assertEquals("removed-id", done.tagId)
        val legacy = FocusSessionEdit(done.id, done.date.minusDays(1), 120, tagId = "ignored")
        val moved = (service.updateSession(legacy) as WriteResult.Ok).value
        assertEquals("removed-id", moved.tagId)
        val change = legacy.copy(tagId = "reading", changeTag = true)
        repeat(2) {
            assertEquals(WriteResult.Ok(moved.copy(tagId = "reading")), service.updateSession(change))
        }
        assertEquals(WriteResult.Ok(moved.copy(tagId = null)), service.updateSession(change.copy(tagId = null)))
        assertEquals(120, service.weekSummary(moved.date).totalSeconds)
        assertEquals(1, store.sessions.value.size)
    }

    @Test fun manualRetryCannotOverwriteAnExplicitTagOrRetagAnotherEntry() {
        val day = clock.today().minusDays(1)
        val manual = (service.addManual("one", day, 15, "study") as WriteResult.Ok).value
        assertEquals("study", manual.tagId)
        assertEquals(WriteResult.Ok(manual), service.addManual("one", day, 15, "study"))
        assertEquals(WriteResult.Error(WriteResult.Reason.WRITE_FAILED), service.addManual("one", day, 15, "other"))
        val edit = FocusSessionEdit(manual.id, day, 900)
        val changed = edit.copy(tagId = "writing", changeTag = true)
        assertEquals(WriteResult.Ok(manual.copy(tagId = "writing")), service.updateSession(changed))
        assertEquals(WriteResult.Error(WriteResult.Reason.WRITE_FAILED), service.addManual("one", day, 15, "study"))
        val longer = (service.updateSession(edit.copy(activeSeconds = 1_200)) as WriteResult.Ok).value
        assertEquals("writing", longer.tagId)
        assertNull(longer.displayStartedAt)
        val cleared = edit.copy(activeSeconds = 1_200, changeTag = true)
        assertEquals(WriteResult.Ok(longer.copy(tagId = null)), service.updateSession(cleared))
        assertEquals(1, store.sessions.value.size)
    }

    @Test fun oldEntryPointsStayUntaggedAndCancelledTimerKeepsItsSelectionOutsideTotals() {
        service.startFree("reading")
        advance(10)
        service.cancel()
        assertEquals("reading", store.sessions.value.single().tagId)
        assertEquals(0, service.todaySummary().totalSeconds)
        assertNull((service.start(60) as WriteResult.Ok).value.tagId)
        service.cancel()
        assertNull((service.startFree() as WriteResult.Ok).value.tagId)
        assertNull((service.addManual("m", clock.today(), 5) as WriteResult.Ok).value.tagId)
        assertEquals(300, service.todaySummary().totalSeconds)
    }
}
