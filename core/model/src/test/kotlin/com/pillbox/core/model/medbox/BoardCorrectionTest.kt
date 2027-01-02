package com.pillbox.core.model.medbox

import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.reminder.ReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardCorrectionTest {
    private val today = LocalDate.of(2028, 2, 29)
    private val board = PillBoard("current", today.minusDays(23), createdAt = Instant.EPOCH)
    private val records = PillboxRecords(
        boards = listOf(board),
        currentBoardId = board.id,
        reminderSettings = ReminderSettings(true, LocalTime.of(21, 0)),
    )
    private val log = MedicationLog("log", board.id, today, Instant.parse("2028-02-28T16:07:42.123Z"), 480)

    @Test
    fun eitherInputProducesTheSameLeapDayPreviewWithoutMutatingTheSource() {
        val start = LocalDate.of(2028, 2, 2)
        val preview = records.previewBoardCorrection(board.id, start, today).value()
        assertEquals(preview, records.previewBoardCorrection(board.id, today, today, 28).value())
        assertEquals(start, preview.corrected.startDate)
        assertEquals(today, preview.corrected.endDate)
        assertEquals(24, preview.originalTodayIndex)
        assertEquals(28, preview.correctedTodayIndex)
        assertTrue(preview.affectedRecords.isEmpty())
        assertTrue(preview.canConfirm)
        assertEquals(board, records.boards.single())
        val updated = records.confirmBoardCorrection(preview, today).value()
        assertEquals(board.copy(startDate = start), updated.boards.single())
        assertSame(updated, updated.confirmBoardCorrection(preview, today.plusDays(1)).value())
    }

    @Test
    fun explicitConfirmationKeepsOriginalPlanDateAndOffsetWhenPillKindChanges() {
        val snapshot = records.copy(logs = listOf(log))
        val preview = snapshot.previewBoardCorrection(board.id, today, today, 25).value()
        assertEquals(listOf(BoardCorrectionRecord(log, 24, 25)), preview.affectedRecords)
        assertEquals(PillKind.ACTIVE, preview.original.kindOn(today))
        assertEquals(PillKind.PLACEBO, preview.corrected.kindOn(today))
        val updated = snapshot.confirmBoardCorrection(preview, today).value()
        assertSame(log, updated.logs.single())
        assertEquals(snapshot.reminderSettings, updated.reminderSettings)
        assertEquals(board.id, updated.currentBoardId)
    }

    @Test
    fun neverDropsOrMovesARecordOutsideTheCorrectedRange() {
        val snapshot = records.copy(logs = listOf(log))
        val preview = snapshot.previewBoardCorrection(board.id, today.plusDays(1), today).value()
        assertNull(preview.correctedTodayIndex)
        assertNull(preview.affectedRecords.single().correctedIndex)
        assertFalse(preview.canConfirm)
        assertEquals(WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE), snapshot.confirmBoardCorrection(preview, today))
    }

    @Test
    fun neitherOverlapsNorJumpsOverANeighbourButAllowsAdjacentDates() {
        val previous = board.copy(id = "previous", startDate = board.startDate.minusDays(30))
        val next = board.copy(id = "next", startDate = board.startDate.plusDays(30))
        val snapshot = records.copy(boards = listOf(next, previous, board))
        for (delta in listOf(-60L, -3L, 3L, 60L)) {
            val preview = snapshot.previewBoardCorrection(board.id, board.startDate.plusDays(delta), today).value()
            assertEquals(if (delta < 0) previous else next, preview.conflictingBoard)
            assertFalse(preview.canConfirm)
            assertEquals(WriteResult.Error(Reason.OVERLAPPING_BOARD), snapshot.confirmBoardCorrection(preview, today))
        }
        for (delta in listOf(-2L, 2L)) {
            val preview = snapshot.previewBoardCorrection(board.id, board.startDate.plusDays(delta), today).value()
            assertTrue(preview.canConfirm)
        }
    }

    @Test
    fun stalePreviewCannotOverwriteChangesOrResurrectClearedData() {
        val preview = records.previewBoardCorrection(board.id, today, today).value()
        val stale = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        assertEquals(stale, records.copy(logs = listOf(log)).confirmBoardCorrection(preview, today))
        assertEquals(stale, records.confirmBoardCorrection(preview, today.plusDays(1)))
        assertEquals(stale, PillboxRecords().confirmBoardCorrection(preview, today))
        assertEquals(stale, records.previewBoardCorrection("previous", today, today))
    }

    @Test
    fun invalidIndexAndCalendarOverflowAreRejected() {
        val invalid = WriteResult.Error(Reason.INVALID_BOARD_START)
        assertEquals(invalid, records.previewBoardCorrection(board.id, today, today, 0))
        assertEquals(invalid, records.previewBoardCorrection(board.id, today, today, 29))
        assertEquals(invalid, records.previewBoardCorrection(board.id, LocalDate.MIN, today, 2))
        assertEquals(invalid, records.previewBoardCorrection(board.id, LocalDate.MAX, today))
        assertEquals(LocalDate.MAX, records.previewBoardCorrection(board.id, LocalDate.MAX, today, 28).value().corrected.endDate)
    }

    @Test
    fun serviceRetriesWithoutLosingRecordsOrReschedulingTwice() {
        val persisted = InMemoryPillboxStore(records.copy(logs = listOf(log)))
        var fail = true
        val store = object : PillboxStore by persisted {
            override fun save(records: PillboxRecords) = !fail && persisted.save(records)
        }
        val clock = MutableClock(log.takenAt, ZoneId.of("Asia/Shanghai"))
        var refreshes = 0
        val service = PillboxService(clock, store) { refreshes++ }
        val preview = service.previewBoardCorrection(board.id, today, 28).value()
        assertEquals(WriteResult.Error(Reason.WRITE_FAILED), service.confirmBoardCorrection(preview))
        assertEquals(0, refreshes)
        assertEquals(24, service.boardView(null).todaySlot?.index)
        fail = false
        repeat(2) { assertEquals(preview.corrected, service.confirmBoardCorrection(preview).value()) }
        assertEquals(1, refreshes)
        val restarted = PillboxService(clock, persisted)
        assertEquals(28, restarted.boardView(null).todaySlot?.index)
        assertEquals(log, restarted.boardView(null).todaySlot?.log)
        assertTrue(restarted.reminderPlan(today, today.plusDays(7))!!.dates.isEmpty())
        assertFalse(restarted.isOnMedication(today.plusDays(1)))
    }

    private fun <T> WriteResult<T>.value(): T = (this as WriteResult.Ok).value
}
