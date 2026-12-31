package com.pillbox.app.reminder

import android.app.PendingIntent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.reminder.ReminderCoordinator
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduleStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderPermissionRaceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val clock = TestClock()
    private val alarms = RecordingAlarms()
    private val scheduler = PlatformReminderScheduler(context, clock, alarms = alarms)
    private val store = InMemoryPillboxStore()
    private val pillbox = PillboxService(clock, store) { coordinator.refresh() }
    private val coordinator: ReminderCoordinator by lazy { ReminderCoordinator(clock, scheduler, pillbox) }

    @After
    fun cancelTestAlarms() {
        scheduler.cancelAll()
    }

    @Test
    fun focusPermissionRecoveryAndExactRevocationKeepOneOriginalDeadline() {
        var permission = PermissionState.DENIED
        val focusAlarms = RecordingAlarms()
        val notifications = FocusNotifications(context, scheduler, focusAlarms) { permission }
        val timer = FakeMonotonicTimer(1_000_000_001L)
        val focus = FocusService(clock, InMemoryFocusStore(), timer, notifications)
        val enabled = notifications.status.value.enabled
        try {
            notifications.setEnabled(true)
            focus.start(30)
            assertTrue(focusAlarms.pending.isEmpty())
            assertTrue(notifications.status.value.warning != null)
            timer.advanceSeconds(5)
            assertEquals(5, focus.todaySummary().running?.elapsedSeconds)
            permission = PermissionState.GRANTED
            focusAlarms.successfulExactCallsBeforeRejection = 0
            focus.refreshReminder()
            assertFalse(notifications.status.value.exact)
            assertEquals(RecordingAlarms.Alarm(31_001L, false), focusAlarms.pending.values.single())
            focusAlarms.successfulExactCallsBeforeRejection = null
            repeat(2) { focus.refreshReminder() }
            scheduler.cancelAll()
            assertEquals(RecordingAlarms.Alarm(31_001L, true), focusAlarms.pending.values.single())
            notifications.setEnabled(false)
            assertTrue(focusAlarms.pending.isEmpty())
            notifications.setEnabled(true)
            focus.refreshReminder()
            assertEquals(1, focusAlarms.pending.size)
            focus.pause()
            assertTrue(focusAlarms.pending.isEmpty())
            focus.resume()
            focus.onDataCleared()
            assertTrue(focusAlarms.pending.isEmpty())
        } finally {
            notifications.replace(null)
            notifications.setEnabled(enabled)
        }
    }

    @Test
    fun revocationDuringExactSchedulingReplacesTheEntireWindowWithInexactAlarms() {
        val today = clock.today()
        val dates = listOf(today, today.plusDays(1), today.plusDays(2))
        val time = LocalTime.of(21, 0)
        alarms.successfulExactCallsBeforeRejection = 1

        scheduler.schedule(ReminderPlan(true, time, "test-board", dates))

        assertEquals(2, alarms.exactAttempts)
        assertAlarms(dates, time, exact = false)
        assertFalse(scheduler.exactAlarmAllowed())
    }

    @Test
    fun writesSurviveRevocationAndRecoveryReplacesOnlyTheCurrentPlan() {
        val today = clock.today()
        val board = (pillbox.createBoard(today, 28) as WriteResult.Ok).value
        val evening = LocalTime.of(21, 0)
        pillbox.updateReminder(true, evening)
        assertAlarms(listOf(today), evening, exact = true)

        // 授权检查仍返回 true，但精确 API 拒绝每次排期。
        alarms.successfulExactCallsBeforeRejection = 0
        assertTrue(pillbox.recordTaken(today.minusDays(1), clock.instant.atOffset(ZoneOffset.UTC)) is WriteResult.Ok)
        assertAlarms(listOf(today), evening, exact = false)
        assertTrue(pillbox.markTaken(today) is WriteResult.Ok)
        assertTrue(alarms.pending.isEmpty())
        assertTrue(pillbox.undo(today) is WriteResult.Ok)
        assertAlarms(listOf(today), evening, exact = false)
        assertEquals(setOf(today.minusDays(1)), store.records.value.logs.map { it.date }.toSet())

        val earlier = LocalTime.of(20, 0)
        assertTrue(pillbox.updateReminder(true, earlier) is WriteResult.Ok)
        assertAlarms(listOf(today), earlier, exact = false)

        val tomorrow = today.plusDays(1)
        assertTrue(pillbox.startNextBoard(board.id, tomorrow) is WriteResult.Ok)
        val nextDates = (1L..6L).map(today::plusDays)
        assertAlarms(nextDates, earlier, exact = false)

        alarms.successfulExactCallsBeforeRejection = null
        repeat(2) { coordinator.refresh() }
        assertTrue(coordinator.exactAlarmAllowed())
        assertAlarms(nextDates, earlier, exact = true)

        pillbox.onDataCleared()
        coordinator.refresh()
        assertTrue(alarms.pending.isEmpty())
    }

    @Test
    fun recoverySkipsTakenDaysAndTodaysPassedTrigger() {
        val today = clock.today()
        val time = LocalTime.of(21, 0)
        pillbox.createBoard(today, 1)
        alarms.exactAllowed = false
        pillbox.updateReminder(true, time)
        assertAlarms((0L..6L).map(today::plusDays), time, exact = false)

        val tomorrow = today.plusDays(1)
        clock.instant = tomorrow.atTime(22, 0).toInstant(ZoneOffset.UTC)
        pillbox.markTaken(today)
        alarms.exactAllowed = true
        coordinator.refresh()

        assertAlarms((2L..7L).map(today::plusDays), time, exact = true)
    }

    @Test
    fun clockRollbackAndSchedulerReopenNeverRearmADeliveredDay() {
        val today = clock.today()
        val tomorrow = today.plusDays(1)
        val time = LocalTime.of(21, 0)
        val plan = ReminderPlan(true, time, "synthetic", listOf(today, tomorrow))
        scheduler.schedule(plan)
        clock.instant = today.atTime(time).toInstant(ZoneOffset.UTC)
        var deliveries = 0
        repeat(2) { scheduler.postIfScheduled(today) { deliveries++; true } }
        assertEquals(1, deliveries)

        clock.instant = clock.instant.minusSeconds(60)
        val reopened = PlatformReminderScheduler(context, clock, alarms = alarms)
        alarms.exactAllowed = false
        reopened.schedule(plan)
        assertAlarms(listOf(tomorrow), time, exact = false)
        alarms.exactAllowed = true
        reopened.schedule(plan)
        assertAlarms(listOf(tomorrow), time, exact = true)
        reopened.postIfScheduled(today) { error("已投递的日期不应重复通知") }
        val state = ReminderStateStore(context)
        assertEquals(setOf(tomorrow.toEpochDay()), state.scheduledDates())
        assertEquals(setOf(today.toEpochDay(), tomorrow.toEpochDay()), state.cleanupDates())

        // 打卡后撤销已发通知，再撤销打卡也不重复提醒。
        reopened.schedule(plan.copy(dates = listOf(tomorrow)))
        assertEquals(setOf(tomorrow.toEpochDay()), state.cleanupDates())
        reopened.schedule(plan)
        assertAlarms(listOf(tomorrow), time, exact = true)
    }

    @Test
    fun partialScheduleThenTimeChangeReplacesEveryAlarmAndClearCanBeRetried() {
        val today = clock.today()
        val dates = (0L..6L).map(today::plusDays)
        pillbox.createBoard(today, 1)
        alarms.failExactAttempt = 3
        val evening = LocalTime.of(21, 0)
        assertTrue(pillbox.updateReminder(true, evening) is WriteResult.Ok)
        assertEquals(ReminderScheduleStatus.FAILED, coordinator.scheduleStatus.value)
        assertAlarms(dates.take(2), evening, exact = true)

        val newTime = LocalTime.of(20, 0)
        assertTrue(pillbox.updateReminder(true, newTime) is WriteResult.Ok)
        repeat(2) { coordinator.refresh() }
        assertEquals(ReminderScheduleStatus.SCHEDULED, coordinator.scheduleStatus.value)
        assertAlarms(dates, newTime, exact = true)

        alarms.failNextCancel = true
        assertTrue(pillbox.updateReminder(false, null) is WriteResult.Ok)
        assertEquals(ReminderScheduleStatus.FAILED, coordinator.scheduleStatus.value)
        scheduler.postIfScheduled(today) { error("旧闹钟不能投递") }
        coordinator.refresh()
        assertEquals(ReminderScheduleStatus.IDLE, coordinator.scheduleStatus.value)
        assertTrue(alarms.pending.isEmpty())
    }

    @Test
    fun changedWindowCancelsPartiallyScheduledDatesEvenAfterSchedulerReopens() {
        val start = clock.today().plusMonths(2)
        val dates = (0L..3L).map(start::plusDays)
        val time = LocalTime.of(21, 0)
        alarms.failExactAttempt = 3
        val result = runCatching { scheduler.schedule(ReminderPlan(true, time, "synthetic", dates)) }
        assertTrue(result.isFailure)
        assertAlarms(dates.take(2), time, exact = true)
        val reopened = PlatformReminderScheduler(context, clock, alarms = alarms)
        reopened.schedule(ReminderPlan(true, time, "new-synthetic", listOf(clock.today())))
        assertAlarms(listOf(clock.today()), time, exact = true)
    }

    private fun assertAlarms(dates: List<LocalDate>, time: LocalTime, exact: Boolean) {
        val expected = dates.map { date ->
            RecordingAlarms.Alarm(date.atTime(time).toInstant(ZoneOffset.UTC).toEpochMilli(), exact)
        }
        assertEquals(expected.sortedBy { it.triggerAt }, alarms.pending.values.sortedBy { it.triggerAt })
    }

    private class TestClock : Clock {
        var instant = Instant.parse("2028-02-28T10:00:00Z")
        override fun now(): Instant = instant
        override fun zone() = ZoneOffset.UTC
    }

    private class RecordingAlarms : ReminderAlarms {
        data class Alarm(val triggerAt: Long, val exact: Boolean)

        val pending = mutableMapOf<PendingIntent, Alarm>()
        var exactAllowed = true
        var exactAttempts = 0
        var successfulExactCallsBeforeRejection: Int? = null
        var failExactAttempt: Int? = null
        var failNextCancel = false

        override fun canScheduleExact(): Boolean = exactAllowed

        override fun setExact(triggerAt: Long, intent: PendingIntent) {
            exactAttempts++
            if (exactAttempts == failExactAttempt) error("synthetic set failure")
            successfulExactCallsBeforeRejection?.let { remaining ->
                if (remaining == 0) throw SecurityException("Exact alarm access was revoked")
                successfulExactCallsBeforeRejection = remaining - 1
            }
            pending[intent] = Alarm(triggerAt, exact = true)
        }

        override fun setInexact(triggerAt: Long, intent: PendingIntent) {
            pending[intent] = Alarm(triggerAt, exact = false)
        }

        override fun cancel(intent: PendingIntent) {
            if (failNextCancel) {
                failNextCancel = false
                error("synthetic cancellation failure")
            }
            pending.remove(intent)
        }
    }
}
