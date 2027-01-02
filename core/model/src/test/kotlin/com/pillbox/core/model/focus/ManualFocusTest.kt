package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualFocusTest {
    private val now = Instant.parse("2026-12-31T16:10:00Z")
    private val clock = MutableClock(now, ZoneOffset.ofHours(8))
    private val today = LocalDate.of(2027, 1, 1)
    private val yesterday = today.minusDays(1)
    private val store = FakeFocusStore()
    private val timer = FakeMonotonicTimer()
    private val focus = FocusService(clock, store, timer)

    @Test
    fun emptyDayGainsACompletedEntryWithoutInventingTimesOrCrossMidnightSession() = runBlocking {
        assertTrue(focus.sessionDates().isEmpty())
        val entry = (focus.addManual("dec", yesterday, 25) as WriteResult.Ok).value
        assertEquals("dec", entry.id)
        assertTrue(entry.manual)
        assertEquals(FocusStatus.COMPLETED, entry.status)
        assertEquals(yesterday, entry.date)
        assertEquals(1500, entry.activeSeconds)
        assertEquals(now, entry.startedAt)
        assertEquals(480, entry.offsetMinutes)
        assertNull(entry.displayStartedAt)
        assertNull(entry.endedAt)
        assertNull(entry.displayEndedAt)
        assertFalse(entry.paused)
        assertNull(entry.targetSeconds)
        assertNull(entry.deadlineNanos)
        assertNull(entry.bootCount)
        assertEquals(listOf(entry), focus.observeSessionsOn(yesterday).first())
        assertEquals(listOf(entry), focus.sessionsIn(yesterday, today))
        assertEquals(FocusTodaySummary(0, 0, null), focus.todaySummary())
        assertEquals(WriteResult.Error(Reason.NO_RUNNING_SESSION), focus.finish())
        assertEquals(1500, focus.monthSummary(YearMonth.from(yesterday)).totalSeconds)
        assertTrue(focus.monthSummary(YearMonth.from(today)).isEmpty)

        val january = focus.addManual("jan", today, 15)
        assertEquals(listOf(today, yesterday), focus.observeSessionDates().first())
        assertEquals(FocusTodaySummary(900, 1, null), focus.observeTodaySummary(today).first())
        assertEquals(1, focus.monthSummary(YearMonth.from(today)).activeDayCount)
        val week = focus.observeWeekSummary(today).first()
        assertEquals(2400, week.totalSeconds)
        assertEquals(1500, week.statOn(yesterday)?.totalSeconds)
        assertEquals(900, week.statOn(today)?.totalSeconds)

        val west = FocusService(FixedClock(now, ZoneOffset.ofHours(-8)), store, timer)
        assertEquals(FocusTodaySummary(1500, 1, null), west.todaySummary())
        assertEquals(january, west.addManual("jan", today, 15))
        assertEquals(WriteResult.Error(Reason.FUTURE_SESSION), west.addManual("new", today, 15))
        assertEquals(listOf(today, yesterday), west.sessionDates())
    }

    @Test
    fun validatesIdLocalDateAndMinutesBeforeConvertingToSeconds() {
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), focus.addManual("  ", today, 1))
        assertEquals(WriteResult.Error(Reason.FUTURE_SESSION), focus.addManual("future", today.plusDays(1), 1))
        for (minutes in listOf(-1, 0, 1441, Int.MAX_VALUE)) {
            assertEquals(WriteResult.Error(Reason.INVALID_DURATION), focus.addManual("range", today, minutes))
        }
        assertTrue(store.sessions.value.isEmpty())
        val leapDay = LocalDate.of(2024, 2, 29)
        focus.addManual("first", leapDay, 1)
        focus.addManual("second", leapDay, 1)
        focus.addManual("long", yesterday, 1440)
        assertEquals(120, focus.monthSummary(YearMonth.from(leapDay)).totalSeconds)
        assertEquals(2, focus.sessionsOn(leapDay).size)
        assertEquals(86400, focus.sessionsOn(yesterday).single().activeSeconds)
    }

    @Test
    fun repeatedSaveAndReopenDoNotDuplicateOrOverwriteCorrections() {
        val first = focus.addManual("once", today, 25)
        clock.advanceSeconds(90)
        assertEquals(first, focus.addManual("once", today, 25))
        val reopened = FocusService(clock, store, timer)
        assertEquals(first, reopened.addManual("once", today, 25))
        assertEquals(1, reopened.todaySummary().sessionCount)
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), reopened.addManual("once", today, 20))
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), reopened.addManual("once", yesterday, 25))
        val moved = today.minusWeeks(1)
        val edit = FocusSessionEdit("once", moved, 40 * 60)
        for (seconds in listOf(0, 61, 1441 * 60)) {
            assertEquals(WriteResult.Error(Reason.INVALID_DURATION), reopened.updateSession(edit.copy(activeSeconds = seconds)))
        }
        assertEquals(WriteResult.Error(Reason.FUTURE_SESSION), reopened.updateSession(edit.copy(date = today.plusDays(1))))
        assertEquals(1500, reopened.todaySummary().totalSeconds)
        val changed = (reopened.updateSession(edit) as WriteResult.Ok).value
        assertEquals(WriteResult.Ok(changed), reopened.updateSession(edit))
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), reopened.addManual("once", today, 25))
        assertEquals(now, changed.startedAt)
        assertTrue(changed.manual)
        assertNull(changed.displayStartedAt)
        assertNull(changed.endedAt)
        assertEquals(listOf(changed), reopened.sessionsOn(moved))
        assertTrue(reopened.weekSummary(today).isEmpty)
        assertEquals(2400, reopened.weekSummary(moved).totalSeconds)
        assertEquals(WriteResult.Ok(Unit), reopened.deleteSession("once"))
        assertEquals(WriteResult.Ok(Unit), reopened.deleteSession("once"))
        assertEquals(WriteResult.Error(Reason.SESSION_NOT_FOUND), reopened.addManual("once", today, 25))
        assertTrue(reopened.sessionDates().isEmpty())
        assertTrue(reopened.monthSummary(YearMonth.from(moved)).isEmpty)
    }

    @Test
    fun manualOperationsLeaveCountdownAndCompletionNotificationAlone() {
        val events = mutableListOf<String>()
        val alerts = object : FocusAlerts {
            override fun schedule(sessionId: String, deadlineNanos: Long) { events += "schedule:$sessionId:$deadlineNanos" }
            override fun cancel() { events += "cancel" }
            override fun notifyCompletion(sessionId: String) { events += "notify:$sessionId" }
            override fun reset() { events += "reset" }
        }
        val service = FocusService(clock, store, timer, bootCount = 5, alerts = alerts)
        val running = (service.start(60) as WriteResult.Ok).value
        val id = running.id
        val deadline = requireNotNull(running.deadlineNanos)
        val schedule = "schedule:$id:$deadline"
        timer.advanceSeconds(10)
        clock.advanceSeconds(10)
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), service.addManual(id, today, 1))
        service.addManual("other", yesterday, 1)
        service.updateSession(FocusSessionEdit("other", today, 120))
        service.deleteSession("other")
        service.addManual("manual", today, 25)
        assertEquals(running, store.sessions.value.single { it.id == id })
        assertEquals(10, service.todaySummary().running?.elapsedSeconds)
        assertEquals(1500, service.todaySummary().totalSeconds)
        assertEquals(listOf(schedule), events)
        timer.advanceSeconds(50)
        clock.advanceSeconds(50)
        repeat(2) { service.onAlarm(id, deadline) }
        service.addManual("after", yesterday, 15)
        val completed = (service.finish() as WriteResult.Ok).value
        assertEquals(id, completed.id)
        assertFalse(completed.manual)
        assertEquals(now, completed.displayStartedAt)
        assertEquals(now.plusSeconds(60), completed.displayEndedAt)
        assertEquals(listOf(schedule, "cancel", "notify:$id"), events)
        assertEquals(FocusTodaySummary(1560, 2, null), service.todaySummary())
    }

    @Test
    fun manualWritesDoNotInitiateTimerRecoveryAfterReboot() {
        val beforeRestart = FocusService(clock, store, timer, bootCount = 5)
        val running = (beforeRestart.start(90) as WriteResult.Ok).value
        val reopened = FocusService(clock, store, timer, bootCount = 6)
        reopened.addManual("new", yesterday, 1)
        reopened.updateSession(FocusSessionEdit("new", yesterday, 120))
        reopened.deleteSession("new")
        assertEquals(listOf(running), store.sessions.value)
        assertEquals(RunningState.PAUSED, reopened.todaySummary().running?.state)
        val paused = store.sessions.value.single()
        reopened.addManual("paused", today, 10)
        assertEquals(paused, store.sessions.value.single { it.id == running.id })
        assertEquals(600, reopened.todaySummary().totalSeconds)
    }

    @Test
    fun failedWriteUsesExistingStorageRetryInsteadOfEnqueuingAnotherEntry() {
        val flaky = object : FocusStore by store {
            override var isLoaded = false
            override val storageState = MutableStateFlow(FocusStorageState.LOAD_FAILED)
            var writes = 0
            val persisted = mutableListOf<FocusSession>()

            override fun save(session: FocusSession) {
                writes++
                store.save(session)
                storageState.value = FocusStorageState.SAVE_FAILED
            }

            override fun retry() {
                when (storageState.value) {
                    FocusStorageState.LOAD_FAILED -> isLoaded = true
                    FocusStorageState.SAVE_FAILED -> persisted += sessions.value.single()
                    else -> return
                }
                storageState.value = FocusStorageState.SAVED
            }
        }
        val service = FocusService(clock, flaky, timer)
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), service.addManual("once", today, 25))
        assertEquals(0, flaky.writes)
        service.retryStorage()
        val accepted = service.addManual("once", today, 25)
        assertEquals(FocusStorageState.SAVE_FAILED, service.storageState.value)
        assertEquals(accepted, service.addManual("once", today, 25))
        assertEquals(1, flaky.writes)
        assertEquals(1500, service.todaySummary().totalSeconds)
        repeat(2) { service.retryStorage() }
        assertEquals(FocusStorageState.SAVED, service.storageState.value)
        assertEquals(store.sessions.value, flaky.persisted)
        val reopened = FocusService(clock, FakeFocusStore(flaky.persisted), timer)
        assertEquals(accepted, reopened.addManual("once", today, 25))
        assertEquals(1, reopened.todaySummary().sessionCount)
        flaky.storageState.value = FocusStorageState.CLEAR_FAILED
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), service.addManual("new", today, 1))
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), service.updateSession(FocusSessionEdit("once", today, 60)))
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), service.deleteSession("once"))
        assertEquals(1, flaky.writes)
        assertEquals(1500, service.todaySummary().totalSeconds)
    }
}
