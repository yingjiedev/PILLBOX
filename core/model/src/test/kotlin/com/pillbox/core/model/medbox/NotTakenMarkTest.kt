package com.pillbox.core.model.medbox

import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.reminder.ReminderNotification
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.reminder.SnoozeRules
import com.pillbox.core.model.reminder.SnoozeState
import com.pillbox.core.model.reminder.SnoozeStatus
import com.pillbox.core.model.today.MedicationOverview
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotTakenMarkTest {
    private val today = LocalDate.of(2028, 2, 29)
    private val yesterday = today.minusDays(1)
    private val tomorrow = today.plusDays(1)
    private val time = LocalTime.of(21, 0)
    private val now = today.atTime(0, 5).atZone(ZoneId.of("Asia/Shanghai"))
    private val clock = MutableClock(now.toInstant(), now.zone)
    private val board = PillBoard("current", yesterday, createdAt = now.minusDays(1).toInstant())
    private val initial = PillboxRecords(
        listOf(board), board.id, reminderSettings = ReminderSettings(true, time),
    )
    private val mark = NotTakenMark(board.id, today)
    private val store = InMemoryPillboxStore(initial)
    private var saves = 0
    private val service = PillboxService(clock, store) { saves++ }
    private val stale = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)

    @Test
    fun onlyAnExplicitCommandCreatesAMarkAndAllReadModelsAgree() {
        fun overview() = MedicationOverview.of(service.todaySummary(), service.thumbnail(today))
            as MedicationOverview.Scheduled
        assertEquals(PillRecordState.NotRecorded, overview().record)
        assertTrue(overview().canMarkNotTaken)
        assertEquals(yesterday, overview().backfillDate)
        assertTrue(store.records.value.notTaken.isEmpty())
        repeat(2) { service.markNotTaken(board.id, today, expected = null).value() }
        assertEquals(1, saves)
        assertEquals(setOf(mark), store.records.value.notTaken)
        assertTrue(store.records.value.logs.isEmpty())
        val slot = checkNotNull(service.boardView(null).todaySlot)
        assertEquals(mark, slot.dayRecord)
        assertTrue(slot.notTaken && slot.recorded)
        assertNull(slot.log)
        assertEquals(slot, service.boardView(null).slots[1])
        val dose = overview()
        assertEquals(board.id, dose.boardId)
        assertEquals(PillRecordState.NotTaken, dose.record)
        assertTrue(dose.notTaken && dose.canUndo)
        assertFalse(dose.canMark || dose.canMarkNotTaken)
        assertNull(dose.takenAt)
        val thumbnail = checkNotNull(service.thumbnail(today))
        assertEquals(PillboxThumbnailState.NOT_TAKEN, thumbnail.slots[1].state)
        assertEquals(1, thumbnail.notTakenCount)
        assertEquals(1, thumbnail.unrecordedCount)
        assertEquals(0, thumbnail.takenCount)
        assertEquals(26, thumbnail.plannedCount)
        assertEquals(yesterday, overview().backfillDate)
        service.markNotTaken(board.id, yesterday).value()
        assertNull(overview().backfillDate)
        service.onDataCleared()
        assertEquals(PillboxRecords(), store.records.value)
        assertEquals(WriteResult.Error(Reason.NO_BOARD_FOR_DATE), service.markNotTaken(board.id, today))
    }

    @Test
    fun switchingAndUndoAreAtomicAndStaleConfirmationsCannotOverwriteCorrections() {
        val first = service.markTaken(board.id, today, expected = null).value()
        val earlier = now.minusMinutes(2).toOffsetDateTime()
        val corrected = service.recordTaken(board.id, today, earlier, first).value()
        assertEquals(stale, service.markNotTaken(board.id, today, first))
        assertEquals(stale, service.undo(board.id, today, first))
        assertEquals(corrected, store.records.value.logs.single())
        service.markNotTaken(board.id, today, corrected).value()
        assertTrue(store.records.value.logs.isEmpty())
        assertEquals(stale, service.recordTaken(board.id, today, earlier, corrected))
        assertEquals(stale, service.markTaken(board.id, today, expected = null))
        val actual = service.recordTaken(board.id, today, earlier, mark).value()
        assertTrue(store.records.value.notTaken.isEmpty())
        assertEquals(earlier.toInstant(), actual.takenAt)
        assertEquals(480, actual.offsetMinutes)
        service.markNotTaken(board.id, today).value()
        service.markTaken(today).value()
        assertTrue(store.records.value.notTaken.isEmpty())
        service.markNotTaken(board.id, today).value()
        repeat(2) { service.undo(board.id, today, mark).value() }
        assertEquals(initial, store.records.value)
        assertEquals(8, saves)
    }

    @Test
    fun wrongBoardFutureDateClosedPlanAndFailedWritesLeaveStateUntouched() {
        assertEquals(stale, service.markNotTaken("other", today))
        assertEquals(stale, service.markTaken("other", today))
        assertEquals(stale, service.recordTaken("other", today, now.toOffsetDateTime()))
        assertEquals(stale, service.undo("other", today))
        assertEquals(WriteResult.Error(Reason.FUTURE_MEDICATION), service.markNotTaken(board.id, tomorrow))
        assertEquals(WriteResult.Error(Reason.CLOSED_BOARD), service.markTaken(board.id, yesterday))
        val failing = PillboxService(clock, object : PillboxStore by store {
            override fun save(records: PillboxRecords) = false
        }) { error("Failed writes must not refresh reminders") }
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), failing.markNotTaken(board.id, today))
        assertEquals(initial, store.records.value)
        assertEquals(0, saves)
        val preview = service.previewEndPlan(board.id, yesterday, null).value()
        service.confirmEndPlan(preview, null).value()
        assertEquals(WriteResult.Error(Reason.NO_BOARD_FOR_DATE), service.markNotTaken(board.id, today))
        service.startNextBoard(board.id, today).value()
        assertEquals(stale, service.markNotTaken(board.id, today))
        assertTrue(store.records.value.notTaken.isEmpty())
    }

    @Test
    fun onlyTheMarkedPlanDayLosesDailyAndSnoozedRemindersAndUndoReopensIt() {
        val rules = SnoozeRules(clock, service)
        val offer = SnoozeState(ReminderNotification(today, board.id), time, "test", now.plusDays(1).toInstant())
        val snoozed = checkNotNull(rules.request(offer, offer.token, 10, true))
        fun dates() = checkNotNull(service.reminderPlan(yesterday, tomorrow)).dates
        assertEquals(listOf(today, tomorrow), dates())
        service.markNotTaken(board.id, today).value()
        assertEquals(SnoozeStatus.CANCEL, rules.status(snoozed, true))
        assertEquals(listOf(tomorrow), dates())
        assertEquals(initial.reminderSettings, service.reminderSettings())
        service.undo(today).value()
        assertEquals(listOf(today, tomorrow), dates())
    }

    @Test
    fun historicalMarksKeepTheirLocalPlanDayAcrossBoardsMonthsAndZoneChanges() {
        val prior = board.copy(startDate = today.minusDays(27))
        store.save(initial.copy(boards = listOf(prior)))
        val next = service.startNextBoard(prior.id, tomorrow).value()
        service.markNotTaken(prior.id, today).value()
        assertEquals(listOf(tomorrow), service.reminderPlan(today, tomorrow)?.dates)
        clock.advanceToNextMidnight()
        service.recordTaken(prior.id, yesterday, now.toOffsetDateTime()).value()
        assertEquals(next.id, service.boardView(null).board?.id)
        assertEquals(mark, service.boardView(today).slots.last().dayRecord)
        val february = service.monthReview(YearMonth.from(today))
        assertEquals(1, february.takenDays)
        assertEquals(1, february.notTakenDays)
        assertEquals(2, february.recordedDays)
        assertEquals(26, february.unrecordedDays)
        assertEquals(0, service.monthReview(YearMonth.from(tomorrow)).notTakenDays)
        val moved = PillboxService(MutableClock(clock.now(), ZoneId.of("America/Los_Angeles")), store)
        assertEquals(PillRecordState.NotTaken, (moved.todaySummary() as PillTodaySummary.Configured).state.record)
        assertEquals(listOf(tomorrow), moved.reminderPlan(today, tomorrow)?.dates)
        service.recordTaken(prior.id, today, now.toOffsetDateTime(), mark).value()
        assertEquals(0, service.monthReview(YearMonth.from(today)).notTakenDays)
        service.markNotTaken(prior.id, today).value()
        assertEquals(mark, store.records.value.notTaken.single())
    }

    @Test
    fun correctingOrEndingAPlanCannotDiscardMarksOrReuseAStalePreview() {
        val correction = service.previewBoardCorrection(board.id, today, 3).value()
        val cutoff = service.previewEndPlan(board.id, yesterday, null).value()
        service.markNotTaken(board.id, today).value()
        assertEquals(stale, service.confirmBoardCorrection(correction))
        assertEquals(stale, service.confirmEndPlan(cutoff, null))
        val outside = service.previewBoardCorrection(board.id, tomorrow).value()
        assertFalse(outside.canConfirm)
        assertEquals(stale, service.confirmBoardCorrection(outside))
        val blocked = service.previewEndPlan(board.id, yesterday, null).value()
        assertFalse(blocked.canConfirm)
        assertEquals(listOf(mark), blocked.conflictingLogs)
        val valid = service.previewBoardCorrection(board.id, today, 3).value()
        assertEquals(listOf(BoardCorrectionRecord(mark, 2, 3)), valid.affectedRecords)
        service.confirmBoardCorrection(valid).value()
        service.confirmEndPlan(service.previewEndPlan(board.id, today, null).value(), null).value()
        assertEquals(mark, service.boardView(null).slots.last().dayRecord)
    }

    @Test
    fun continuousSuccessorWithAnExistingMarkCannotBeMovedOrDeletedAfterClockRollback() {
        service.setContinuous(board.id, true).value()
        val next = checkNotNull(store.records.value.plannedBoard(today)).next
        val preview = service.previewBoardCorrection(board.id, today, 3).value()
        val futureMark = NotTakenMark(next.id, next.startDate)
        val snapshot = store.records.value.copy(notTaken = setOf(futureMark))
        store.save(snapshot)
        assertEquals(stale, service.setContinuous(board.id, false))
        assertEquals(stale, service.previewBoardCorrection(board.id, today, 3))
        assertEquals(stale, service.confirmBoardCorrection(preview))
        val end = service.previewEndPlan(board.id, today, null).value()
        assertEquals(listOf(futureMark), end.conflictingLogs)
        assertEquals(stale, service.confirmEndPlan(end, null))
        assertFalse(next.startDate in service.reminderPlan(today, next.startDate)!!.dates)
        assertEquals(snapshot, store.records.value)
    }

    private fun <T> WriteResult<T>.value() = (this as WriteResult.Ok).value
}
