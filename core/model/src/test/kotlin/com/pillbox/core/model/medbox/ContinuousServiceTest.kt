package com.pillbox.core.model.medbox

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.reminder.ReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinuousServiceTest {
    private val clock = object : Clock {
        var time = Instant.parse("2027-12-31T02:00:00Z")
        var location = ZoneId.of("Asia/Shanghai")
        override fun now() = time
        override fun zone() = location
    }
    private val today = clock.today()
    private val tomorrow = today.plusDays(1)
    private val alarm = LocalTime.of(21, 0)
    private val saved = InMemoryPillboxStore()
    private var reject = false
    private val writes = mutableListOf<PillboxRecords>()
    private val store = object : PillboxStore by saved {
        override fun save(records: PillboxRecords): Boolean {
            if (reject) return false
            writes += records
            return saved.save(records)
        }
    }
    private var refreshes = 0
    private val service = PillboxService(clock, store) { refreshes++ }
    private val unavailable = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    private val failed = WriteResult.Error(Reason.WRITE_FAILED)

    @Test
    fun creationCommitsBothBoardsOnceAndDoesNotTurnOnReminders() {
        reject = true
        assertEquals(failed, service.createBoard(today, 28, continuous = true))
        assertEquals(PillboxRecords(), saved.records.value)
        assertEquals(0, refreshes)
        reject = false
        val current = service.createBoard(today, 28, continuous = true).value()
        assertEquals(current, service.createBoard(today, 28, continuous = true).value())
        val data = writes.single()
        assertEquals(2, data.boards.size)
        assertEquals(current.id, data.currentBoardId)
        assertEquals(tomorrow, data.boards.last().startDate)
        assertEquals(1, refreshes)
        assertNull(service.reminderPlan(today, today.plusDays(6)))
        val view = service.boardView(null)
        assertTrue(view.continuous)
        assertFalse(view.canStartNextBoard)
        assertTrue(view.history.isEmpty())
        assertFalse(service.boardView(tomorrow).isCurrent)
        assertEquals(unavailable, service.startNextBoard(current.id, tomorrow))
        assertEquals(WriteResult.Error(Reason.FUTURE_MEDICATION), service.markTaken(tomorrow))
    }

    @Test
    fun existingBoardKeepsItsSettingAndReminderToggleIsIndependent() {
        val current = service.createBoard(today, 28).value()
        service.updateReminder(true, alarm).value()
        val restarted = PillboxService(clock, store)
        restarted.rollContinuous().value()
        assertFalse(restarted.boardView(null).continuous)
        assertEquals(listOf(today), restarted.reminderPlan(today, tomorrow)!!.dates)
        assertTrue(restarted.boardView(null).canStartNextBoard)
        val count = writes.size
        repeat(2) { restarted.setContinuous(current.id, true).value() }
        assertEquals(count + 1, writes.size)
        assertEquals(listOf(today, tomorrow), restarted.reminderPlan(today, tomorrow)!!.dates)
        restarted.updateReminder(false, null).value()
        assertTrue(restarted.boardView(null).continuous)
        assertNull(restarted.reminderPlan(today, tomorrow))
        restarted.updateReminder(true, null).value()
        repeat(2) { restarted.setContinuous(current.id, false).value() }
        assertEquals(count + 4, writes.size)
        assertEquals(ReminderSettings(true, alarm), restarted.reminderSettings())
        assertEquals(listOf(today), restarted.reminderPlan(today, tomorrow)!!.dates)
        assertEquals(listOf(current), saved.records.value.boards)
        clock.time = Instant.parse("2028-01-01T02:00:00Z")
        restarted.rollContinuous().value()
        assertEquals(PillTodaySummary.NoPlanForToday, restarted.todaySummary())
        assertEquals(unavailable, restarted.setContinuous(current.id, true))
    }

    @Test
    fun offlineReadPathsAgreeBeforeTheSingleDurableRollover() = runTest {
        service.createBoard(today, 28, continuous = true).value()
        service.updateReminder(true, alarm).value()
        val oldLog = service.markTaken(today).value()
        val before = saved.records.value
        val count = writes.size
        clock.time = Instant.parse("2028-02-29T02:00:00Z")
        val leap = clock.today()
        val restarted = PillboxService(clock, store)
        val view = restarted.boardView(null)
        val current = checkNotNull(view.board)
        assertEquals(4, view.todaySlot?.index)
        assertEquals(current.id, restarted.thumbnail(leap)?.boardId)
        assertEquals(current.id, (restarted.todaySummary() as PillTodaySummary.Configured).state.boardId)
        assertEquals(view, restarted.observeBoard(null, leap).first())
        assertEquals(restarted.todaySummary(), restarted.observeSummary(leap).first())
        val month = restarted.monthReview(YearMonth.from(leap))
        assertEquals(month, restarted.observeMonthReview(YearMonth.from(leap), leap).first())
        assertEquals(29, month.unrecordedDays)
        assertTrue(restarted.isOnMedication(leap.minusDays(3)))
        assertEquals(current.id, restarted.reminderPlan(leap, leap.plusDays(6))!!.boardIdsByDate[leap])
        assertEquals(3, view.history.size)
        assertTrue(view.history.all { it.startDate < current.startDate })
        assertSame(before, saved.records.value)
        repeat(2) { restarted.rollContinuous().value() }
        assertEquals(count + 1, writes.size)
        val active = saved.records.value
        assertEquals(current.id, active.currentBoardId)
        assertEquals(1, active.boards.count { it.startDate > leap })
        assertEquals(oldLog, active.logs.single())
        assertEquals(oldLog, restarted.boardView(today).slots.last().log)
        assertEquals(WriteResult.Error(Reason.CLOSED_BOARD), restarted.markTaken(today))
        val history = restarted.recordTaken(today, OffsetDateTime.parse("2027-12-31T09:00:00+08:00")).value()
        assertEquals(oldLog.boardId, history.boardId)
        assertEquals(oldLog.id, history.id)
    }

    @Test
    fun timeZoneRollbackOnlyAllowsThePreviousBoardsFinalDayWithoutChangingOwnership() {
        val old = service.createBoard(today, 28, continuous = true).value()
        service.updateReminder(true, alarm).value()
        val planned = checkNotNull(saved.records.value.plannedBoard(today)).next
        clock.time = Instant.parse("2027-12-31T16:01:00Z")
        val fresh = service.markTaken(tomorrow).value()
        assertEquals(planned.id, fresh.boardId)
        assertEquals(planned.id, saved.records.value.currentBoardId)
        clock.location = ZoneId.of("America/Los_Angeles")
        assertEquals(today, clock.today())
        service.rollContinuous().value()
        assertEquals(planned.id, service.boardView(null).board?.id)
        assertEquals(old.id, service.boardView(null).todaySlot?.boardId)
        assertEquals(old.id, service.thumbnail(today)?.boardId)
        assertEquals(listOf(today), service.reminderPlan(today, tomorrow)!!.dates)
        val last = service.markTaken(today).value()
        assertEquals(old.id, last.boardId)
        assertEquals(-480, last.offsetMinutes)
        assertEquals(480, fresh.offsetMinutes)
        assertTrue(service.reminderPlan(today, tomorrow)!!.dates.isEmpty())
        assertEquals(unavailable, service.setContinuous(old.id, false))
        clock.location = ZoneId.of("Asia/Shanghai")
        assertEquals(fresh, service.boardView(null).todaySlot?.log)
        service.undo(today).value()
        assertEquals(listOf(fresh), saved.records.value.logs)
    }

    @Test
    fun correctionMovesTheFutureBoardInPlaceAndRefreshesDateOwnership() {
        val current = service.createBoard(today, 28, continuous = true).value()
        service.updateReminder(true, alarm).value()
        val dose = service.markTaken(today).value()
        val before = saved.records.value
        val next = checkNotNull(before.plannedBoard(today)).next
        val through = tomorrow.plusDays(1)
        assertEquals(next.id, service.reminderPlan(today, through)!!.boardIdsByDate[tomorrow])
        val change = service.previewBoardCorrection(current.id, today, 27).value()
        assertTrue(change.canConfirm)
        assertEquals(27, change.correctedTodayIndex)
        assertSame(before, saved.records.value)
        val count = refreshes
        reject = true
        assertEquals(failed, service.confirmBoardCorrection(change))
        assertSame(before, saved.records.value)
        reject = false
        repeat(2) { service.confirmBoardCorrection(change).value() }
        assertEquals(count + 1, refreshes)
        assertEquals(next.copy(startDate = through), saved.records.value.plannedBoard(today)?.next)
        assertEquals(mapOf(tomorrow to current.id, through to next.id), service.reminderPlan(today, through)!!.boardIdsByDate)
        assertEquals(dose, saved.records.value.logs.single())
        assertTrue(service.boardView(null).continuous)
    }

    @Test
    fun previousBoardStillBlocksCorrectionAndTheFutureOneIsNotHistory() {
        val previous = service.createBoard(today, 28, continuous = true).value()
        clock.time = Instant.parse("2028-01-01T01:00:00Z")
        service.rollContinuous().value()
        val view = service.boardView(null)
        val current = checkNotNull(view.board)
        assertEquals(listOf(previous), view.history)
        val change = service.previewBoardCorrection(current.id, tomorrow, 2).value()
        assertEquals(previous, change.conflictingBoard)
        val before = saved.records.value
        assertEquals(WriteResult.Error(Reason.OVERLAPPING_BOARD), service.confirmBoardCorrection(change))
        assertSame(before, saved.records.value)
        assertEquals(unavailable, service.previewBoardCorrection(previous.id, today))
    }

    @Test
    fun endingAtNaturalBoundaryIncludesNextPackAndOnlyScheduledFutureReminders() {
        val current = service.createBoard(today, 28, continuous = true).value()
        service.updateReminder(true, alarm).value()
        val dose = service.markTaken(today).value()
        val through = today.plusDays(6)
        val schedule = service.reminderPlan(today, through)
        val before = saved.records.value
        val preview = service.previewEndPlan(current.id, today, schedule).value()
        assertEquals(28, preview.cancelledPlanDates.size)
        assertEquals(tomorrow, preview.cancelledPlanDates.first())
        assertEquals(through, preview.cancelledReminderDates.last())
        assertEquals(6, preview.cancelledReminderDates.size)
        assertEquals(unavailable, service.confirmEndPlan(preview, null))
        assertSame(before, saved.records.value)
        val count = refreshes
        repeat(2) { service.confirmEndPlan(preview, schedule).value() }
        assertEquals(count + 1, refreshes)
        assertEquals(listOf(current.copy(lastPlannedDate = today)), saved.records.value.boards)
        assertEquals(dose, saved.records.value.logs.single())
        assertFalse(service.boardView(null).continuous)
        assertTrue(service.reminderPlan(today, through)!!.dates.isEmpty())
        assertEquals(unavailable, service.setContinuous(current.id, true))
        clock.time = Instant.parse("2028-01-01T01:00:00Z")
        service.rollContinuous().value()
        assertEquals(PillTodaySummary.NoPlanForToday, service.todaySummary())
    }

    @Test
    fun earlyEndRequiresFreshPreviewAndPreservesTodayWhenThereIsNoReminder() {
        val current = service.createBoard(today, 2, continuous = true).value()
        val original = service.previewEndPlan(current.id, today, null).value()
        assertEquals(54, original.cancelledPlanDates.size)
        assertTrue(original.cancelledReminderDates.isEmpty())
        service.setContinuous(current.id, false).value()
        assertEquals(unavailable, service.confirmEndPlan(original, null))
        val updated = service.previewEndPlan(current.id, today, null).value()
        assertEquals(26, updated.cancelledPlanDates.size)
        service.confirmEndPlan(updated, null).value()
        assertEquals(current.id, service.markTaken(today).value().boardId)
        assertFalse(service.isOnMedication(tomorrow))
    }

    @Test
    fun failedRollAndOldSwitchCannotRemoveAnyRealRecords() {
        val old = service.createBoard(today, 28, continuous = true).value()
        val dose = service.markTaken(today).value()
        val before = saved.records.value
        clock.time = Instant.parse("2028-03-12T16:30:00Z")
        val count = refreshes
        reject = true
        assertEquals(failed, service.rollContinuous())
        assertEquals(failed, service.markTaken(clock.today()))
        assertSame(before, saved.records.value)
        assertEquals(count, refreshes)
        reject = false
        assertEquals(unavailable, service.setContinuous(old.id, false))
        val projectedId = service.boardView(null).board?.id
        val newDose = service.markTaken(clock.today()).value()
        assertEquals(projectedId, newDose.boardId)
        assertEquals(listOf(dose, newDose), saved.records.value.logs)
        assertEquals(count + 1, refreshes)
        service.onDataCleared()
        service.rollContinuous().value()
        assertEquals(PillboxRecords(), saved.records.value)
    }

    private fun <T> WriteResult<T>.value(): T = (this as WriteResult.Ok).value
}
