package com.pillbox.core.model.medbox

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.reminder.ReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PillboxServiceTest {
    private val clock = TestClock()
    private val store = InMemoryPillboxStore()
    private val service = PillboxService(clock, store)

    @Test
    fun previewMatchesSavedBoardAtEveryPositionIncludingLeapDayAndYearBoundary() {
        for (date in listOf(LocalDate.of(2027, 1, 2), LocalDate.of(2028, 2, 29))) {
            for (index in 1..28) {
                val plan = checkNotNull(initialBoardPlan(date, index))
                val records = InMemoryPillboxStore()
                val board = PillboxService(clock, records).createBoard(date, index, plan.canContinue(clock.today())).value()
                assertEquals(index, board.indexOf(date))
                assertEquals(plan.startDate, board.startDate)
                assertEquals(plan.endDate, board.endDate)
                assertEquals(plan.endDate.plusDays(1), records.records.value.boards.last().startDate)
                assertTrue(records.records.value.dayRecords.none())
                assertTrue(plan.canContinue(plan.endDate))
                assertFalse(plan.canContinue(plan.endDate.plusDays(1)))
            }
        }
    }

    @Test
    fun initialBoardMustFitEntirelyWithinBackupYears() {
        val invalid = WriteResult.Error(Reason.INVALID_BOARD_START)
        for (date in listOf(LocalDate.MIN, LocalDate.of(1, 1, 1), LocalDate.of(9999, 12, 31), LocalDate.MAX)) {
            assertEquals(invalid, service.createBoard(date, 2))
        }
        assertTrue(store.records.value.boards.isEmpty())
        val last = LocalDate.of(9999, 12, 31)
        assertFalse(checkNotNull(initialBoardPlan(last, 28)).canContinue(clock.today()))
        assertTrue(checkNotNull(initialBoardPlan(last.minusDays(28), 28)).canContinue(clock.today()))
        assertEquals(last, service.createBoard(last, 28).value().endDate)
    }

    @Test
    fun editingOverlapsPreservesTheOriginalOffsetAndGapsRejectNewTimes() {
        val zone = ZoneId.of("America/New_York")
        val second = OffsetDateTime.parse("2026-11-01T01:30:00-05:00")
        assertEquals(second.plusMinutes(1), resolveMedicationTime(second.toLocalDateTime().plusMinutes(1), zone, second))
        val gap = LocalDateTime.parse("2026-03-08T02:30:00")
        assertNull(resolveMedicationTime(gap, zone, null))
        val original = OffsetDateTime.parse("2026-03-08T02:30:00.123+08:00")
        assertEquals(original, resolveMedicationTime(gap, zone, original))
    }

    @Test
    fun opensAtCurrentPillAndShowsEveryPlannedDateAndKind() {
        assertEquals(PillTodaySummary.NotConfigured, service.todaySummary())
        assertEquals(WriteResult.Error(Reason.INVALID_BOARD_START), service.createBoard(clock.today(), 29))
        val board = service.createBoard(clock.today(), 13).value()
        assertEquals(board, service.createBoard(clock.today(), 13).value())

        val slots = service.boardView(null).slots
        assertEquals(28, slots.size)
        assertEquals(LocalDate.parse("2026-11-25"), slots.first().date)
        assertEquals(LocalDate.parse("2026-12-22"), slots.last().date)
        assertEquals(24, slots.count { it.kind == PillKind.ACTIVE })
        assertEquals(4, slots.count { it.kind == PillKind.PLACEBO })
        assertTrue(slots.all { it.log == null })
        assertEquals(13, (service.todaySummary() as PillTodaySummary.Configured).state.pillIndex)
    }

    @Test
    fun duplicateMarksUpdateOneLogAndUndoIsSafeToRetry() {
        service.createBoard(clock.today(), 13).value()
        val first = service.markTaken(clock.today()).value()
        clock.instant = clock.instant.plusSeconds(60)
        val second = service.markTaken(clock.today()).value()

        assertEquals(first.id, second.id)
        assertEquals(clock.instant, second.takenAt)
        assertEquals(listOf(second), store.records.value.logs)
        assertEquals(second, service.boardView(null).slots[12].log)
        service.undo(clock.today()).value()
        service.undo(clock.today()).value()
        assertTrue(store.records.value.logs.isEmpty())
        assertEquals(PillRecordState.NotRecorded, (service.todaySummary() as PillTodaySummary.Configured).state.record)
    }

    @Test
    fun backfillAndCorrectionRetainPlanDateAcrossMidnightAndZoneChanges() {
        service.createBoard(clock.today(), 13).value()
        val planned = clock.today().minusDays(1)
        val backfill = service.recordTaken(planned, OffsetDateTime.parse("2026-12-07T00:05:00+08:00")).value()
        val corrected = service.recordTaken(planned, OffsetDateTime.parse("2026-12-06T23:59:00+08:00")).value()
        assertEquals(backfill.id, corrected.id)
        assertEquals(planned, corrected.date)
        assertEquals(Instant.parse("2026-12-06T15:59:00Z"), corrected.takenAt)
        assertEquals(480, corrected.offsetMinutes)
        assertEquals(13, (service.todaySummary() as PillTodaySummary.Configured).state.pillIndex)

        clock.zone = ZoneId.of("America/New_York")
        val state = (service.todaySummary() as PillTodaySummary.Configured).state
        assertEquals(planned, state.planDate)
        assertEquals(12, state.pillIndex)
        assertEquals(PillRecordState.Taken(corrected.takenAt, 480), state.record)
        assertEquals(corrected, store.records.value.logs.single())
    }

    @Test
    fun markAfterMidnightUsesTheNewDateAndFutureWritesAreRejected() {
        clock.instant = Instant.parse("2026-12-06T15:59:00Z")
        val firstDate = clock.today()
        service.createBoard(firstDate, 12).value()
        service.markTaken(firstDate).value()
        assertEquals(WriteResult.Error(Reason.FUTURE_MEDICATION), service.markTaken(firstDate.plusDays(1)))
        clock.instant = clock.instant.plusSeconds(120)
        val second = service.markTaken(clock.today()).value()
        assertEquals(firstDate.plusDays(1), second.date)
        assertEquals(2, store.records.value.logs.size)
        assertEquals(
            WriteResult.Error(Reason.FUTURE_MEDICATION),
            service.recordTaken(clock.today(), OffsetDateTime.parse("2026-12-07T00:02:00+08:00")),
        )
    }

    @Test
    fun rolloverPreservesHistoryAndKeepsTheLastDayWritable() {
        val old = service.createBoard(clock.today(), 13).value()
        val nextDate = old.endDate.plusDays(1)
        assertEquals(WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE), service.startNextBoard(old.id, nextDate))
        val log = service.markTaken(clock.today()).value()
        clock.instant = Instant.parse("2026-12-22T13:00:00Z")
        assertTrue(service.boardView(null).canStartNextBoard)
        assertEquals(WriteResult.Error(Reason.OVERLAPPING_BOARD), service.startNextBoard(old.id, old.endDate))
        val next = service.startNextBoard(old.id, nextDate).value()
        assertEquals(next, service.startNextBoard(old.id, nextDate).value())
        assertEquals(listOf(old, next), store.records.value.boards)

        // 换板当天仍可补记上一板最后一粒，避免板末记录丢失。
        val endOfOld = service.todaySummary() as PillTodaySummary.Configured
        assertEquals(old.endDate, endOfOld.state.planDate)
        assertTrue(endOfOld.state.canEditRecord)
        val lastDose = service.markTaken(old.endDate).value()
        assertEquals(old.endDate, lastDose.date)
        assertEquals(old.id, service.boardView(null).todaySlot?.boardId)
        assertEquals(lastDose, service.boardView(null).todaySlot?.log)

        val history = service.boardView(log.date)
        assertEquals(old, history.board)
        assertTrue(history.slots.single { it.date == log.date }.editable)
        assertEquals(log, history.slots.single { it.date == log.date }.log)
        assertEquals(WriteResult.Ok(Unit), service.undo(log.date))
        assertEquals(next, service.boardView(LocalDate.parse("2026-11-01")).board)
        assertFalse(service.boardView(LocalDate.parse("2026-11-01")).hasRequestedDate)

        // 上一板可以更正，但不可用当前时刻一键覆盖。
        clock.instant = Instant.parse("2026-12-23T13:00:00Z")
        assertEquals(WriteResult.Error(Reason.CLOSED_BOARD), service.markTaken(old.endDate))
        assertTrue(service.boardView(old.endDate).slots.single { it.date == old.endDate }.editable)

        clock.instant = Instant.parse("2027-01-01T00:00:00Z")
        assertEquals(9, next.indexOf(LocalDate.parse("2026-12-31")))
        assertEquals(10, (service.todaySummary() as PillTodaySummary.Configured).state.pillIndex)
        clock.instant = Instant.parse("2027-01-20T00:00:00Z")
        assertEquals(PillTodaySummary.NoPlanForToday, service.todaySummary())
    }

    @Test
    fun undoWithoutRecordIsIdempotentEvenAfterBoardEnds() {
        service.createBoard(clock.today(), 28).value()
        val date = clock.today()
        clock.instant = Instant.parse("2026-12-08T02:00:00Z")
        assertEquals(WriteResult.Ok(Unit), service.undo(date))
    }

    @Test
    fun historicalCorrectionRetriesKeepOwnershipAndCurrentScheduleAcrossNewYear() {
        clock.instant = Instant.parse("2027-01-01T02:00:00Z")
        val yesterday = clock.today().minusDays(1)
        var fail = false
        val module = PillboxService(clock, object : PillboxStore by store {
            override fun save(records: PillboxRecords): Boolean = !fail && store.save(records)
        })
        val old = module.createBoard(yesterday, 28).value()
        val current = module.startNextBoard(old.id, clock.today()).value()
        module.updateReminder(true, LocalTime.of(21, 0)).value()
        val today = clock.today()
        fun schedule() = module.reminderPlan(old.startDate, today.plusDays(6))!!
        val expected = schedule()
        val initial = store.records.value
        val actual = OffsetDateTime.parse("2027-01-01T00:04:01.125+08:00")
        fail = true
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), module.recordTaken(yesterday, actual))
        assertEquals(initial, store.records.value)
        fail = false
        val first = module.recordTaken(yesterday, actual).value()
        assertEquals(first, module.recordTaken(yesterday, actual).value())
        assertEquals(old.id, first.boardId)
        assertEquals(yesterday, first.date)
        assertEquals(actual.toInstant(), first.takenAt)
        assertEquals(actual.offset.totalSeconds / 60, first.offsetMinutes)
        assertEquals(expected, schedule())
        assertEquals(setOf(current.id), schedule().boardIdsByDate.values.toSet())
        assertEquals(current.id, store.records.value.currentBoardId)
        assertEquals(1, module.monthReview(java.time.YearMonth.from(yesterday)).recordedDays)
        assertEquals(0, module.monthReview(java.time.YearMonth.from(today)).recordedDays)
        val correction = actual.minusHours(2)
        val edited = module.recordTaken(yesterday, correction).value()
        assertEquals(first.id, edited.id)
        assertEquals(edited, store.records.value.logs.single())
        assertEquals(correction.toInstant(), edited.takenAt)
        assertEquals(correction.offset.totalSeconds / 60, edited.offsetMinutes)
        assertEquals(expected, schedule())
        repeat(2) { module.undo(yesterday).value() }
        assertEquals(initial, store.records.value)
        assertEquals(expected, schedule())
    }

    @Test
    fun leapDayOnAnOlderBoardRetainsItsTimeOffsetAndSkipsGapsAndFutureDates() {
        clock.instant = Instant.parse("2028-05-01T01:30:00Z")
        val leap = LocalDate.of(2028, 2, 29)
        val old = service.createBoard(leap, 28).value()
        val middle = service.startNextBoard(old.id, leap.plusDays(2)).value()
        val current = service.startNextBoard(middle.id, clock.today()).value()
        val actual = OffsetDateTime.parse("2028-03-01T00:12:00+08:00")
        val entry = service.recordTaken(leap, actual).value()
        clock.zone = ZoneId.of("America/Los_Angeles")
        assertEquals(entry, service.boardView(leap).slots.last().log)
        assertEquals(old.id, entry.boardId)
        assertEquals(actual.toInstant(), entry.takenAt)
        assertEquals(actual.offset.totalSeconds / 60, entry.offsetMinutes)
        assertEquals(WriteResult.Error(Reason.NO_BOARD_FOR_DATE), service.recordTaken(leap.plusDays(1), actual))
        assertEquals(WriteResult.Error(Reason.FUTURE_MEDICATION), service.recordTaken(current.startDate, actual))
        assertEquals(WriteResult.Error(Reason.FUTURE_MEDICATION), service.recordTaken(leap, actual.plusYears(1)))
        assertEquals(entry, store.records.value.logs.single())
        assertEquals(current.id, store.records.value.currentBoardId)
    }

    @Test
    fun clearingDataResetsToUnconfigured() {
        service.createBoard(clock.today(), 13).value()
        service.onDataCleared()

        assertEquals(PillTodaySummary.NotConfigured, service.todaySummary())
        assertTrue(store.records.value.boards.isEmpty())
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun leapDayGetsItsOwnSlot() {
        val board = service.createBoard(LocalDate.parse("2028-02-20"), 1).value()
        assertEquals(LocalDate.parse("2028-02-29"), board.dateOf(10))
        assertEquals(LocalDate.parse("2028-03-01"), board.dateOf(11))
    }

    @Test
    fun reminderReadsOnlyTheirWindowAndSkipCompletedDates() {
        val reminderStore = InMemoryPillboxStore(
            PillboxRecords(reminderSettings = ReminderSettings(enabled = true, time = LocalTime.of(21, 0))),
        )
        var refreshes = 0
        val module = PillboxService(clock, reminderStore) { refreshes++ }
        val start = clock.today().minusDays(2)
        val through = clock.today().plusDays(2)
        assertNull(module.reminderPlan(start, through))
        val board = module.createBoard(start, 1).value()
        module.markTaken(clock.today()).value()
        val plan = checkNotNull(module.reminderPlan(start, through))
        assertEquals(setOf(board.id), plan.boardIdsByDate.values.toSet())
        assertEquals(listOf(clock.today().plusDays(1), through), plan.dates)
        module.undo(clock.today()).value()
        assertEquals(clock.today(), module.reminderPlan(start, through)?.dates?.first())
        assertEquals(3, refreshes)
        assertNull(service.reminderPlan(start, through))
    }

    @Test
    fun failedCommitLeavesTheVisibleBoardUnchangedAndCanBeRetried() {
        var fail = false
        val failingStore = object : PillboxStore by store {
            override fun save(records: PillboxRecords): Boolean = !fail && store.save(records)
        }
        val module = PillboxService(clock, failingStore)
        val old = module.createBoard(clock.today(), 28).value()
        val next = clock.today().plusDays(1)
        fail = true
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), module.startNextBoard(old.id, next))
        assertEquals(old, module.boardView(null).board)
        assertTrue(module.boardView(null).history.isEmpty())
        fail = false
        assertEquals(next, module.startNextBoard(old.id, next).value().startDate)
    }

    private fun <T> WriteResult<T>.value() = (this as WriteResult.Ok).value

    private class TestClock : Clock {
        var instant: Instant = Instant.parse("2026-12-07T02:00:00Z")
        var zone: ZoneId = ZoneId.of("Asia/Shanghai")
        override fun now() = instant
        override fun zone() = zone
    }
}
