package com.pillbox.core.model.medbox

import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EndPlanTest {
    private val now = ZonedDateTime.parse("2027-01-01T20:00:00+08:00[Asia/Shanghai]")
    private val today = now.toLocalDate()
    private val yesterday = today.minusDays(1)
    private val tomorrow = today.plusDays(1)
    private val board = PillBoard("current", LocalDate.of(2026, 12, 15), createdAt = Instant.EPOCH)
    private val log = MedicationLog("late", board.id, yesterday, Instant.parse("2026-12-31T17:03:00Z"), 480)
    private val records = PillboxRecords(listOf(board), board.id, listOf(log))
    private val scheduled = ReminderPlan(
        enabled = true,
        time = LocalTime.of(21, 0),
        boardIdsByDate = mapOf(today to board.id, tomorrow to board.id),
    )
    private val unavailable = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)

    @Test
    fun cutoffIsInclusiveAndKeepsARecordEnteredAfterMidnight() {
        val preview = records.previewEndPlan(board.id, yesterday, now, scheduled).value()
        assertEquals((0L..10L).map(today::plusDays), preview.cancelledPlanDates)
        assertEquals(listOf(today, tomorrow), preview.cancelledReminderDates)
        assertTrue(preview.canConfirm)
        val end = records.confirmEndPlan(preview, now, scheduled).value()
        assertEquals(board.startDate..yesterday, end.plannedDates(board))
        assertEquals(28, records.boards.single().pillCount)
        assertSame(log, records.logs.single())
        assertEquals(PlanEnd(board.id, yesterday), end)
        assertTrue(end.applyTo(scheduled).dates.isEmpty())
    }

    @Test
    fun futureCutoffDoesNotCancelTodayOrAnotherBoard() {
        val later = tomorrow.plusDays(1)
        val next = board.endDate.plusDays(1)
        val plan = scheduled.copy(boardIdsByDate = scheduled.boardIdsByDate + mapOf(later to board.id, next to "next"))
        val preview = records.previewEndPlan(board.id, tomorrow, now, plan).value()
        assertEquals(listOf(later), preview.cancelledReminderDates)
        val kept = preview.end.applyTo(plan)
        assertEquals(listOf(today, tomorrow, next), kept.dates)
        assertEquals("next", kept.boardIdsByDate[next])
        assertEquals(kept, preview.end.applyTo(kept))
    }

    @Test
    fun actualCancellationsExcludeDisabledMissingAndElapsedAlarms() {
        for (plan in listOf(null, scheduled.copy(enabled = false))) {
            val preview = records.previewEndPlan(board.id, yesterday, now, plan).value()
            assertTrue(preview.cancelledPlanDates.isNotEmpty())
            assertTrue(preview.cancelledReminderDates.isEmpty())
        }
        val atTime = records.previewEndPlan(board.id, yesterday, now.plusHours(1), scheduled).value()
        assertEquals(listOf(tomorrow), atTime.cancelledReminderDates)
        val naturalEnd = records.previewEndPlan(board.id, board.endDate, now, scheduled).value()
        assertTrue(naturalEnd.cancelledPlanDates.isEmpty())
    }

    @Test
    fun aLogAfterCutoffBlocksBothPreviewConfirmationAndRestart() {
        val recent = log.copy(id = "recent", date = today)
        val snapshot = records.copy(logs = listOf(log, recent))
        val preview = snapshot.previewEndPlan(board.id, yesterday, now, scheduled).value()
        assertFalse(preview.canConfirm)
        assertEquals(listOf(recent), preview.conflictingLogs)
        assertEquals(unavailable, snapshot.confirmEndPlan(preview, now, scheduled))
        val inconsistent = snapshot.copy(boards = listOf(board.copy(lastPlannedDate = yesterday)))
        assertFalse(inconsistent.canStartBoardAfter(preview.end, today))
    }

    @Test
    fun repeatedConfirmationAcceptsSavedEndButCannotOverwriteOrReviveIt() {
        val preview = records.previewEndPlan(board.id, yesterday, now, scheduled).value()
        val saved = records.confirmEndPlan(preview, now, scheduled).value()
        val restored = records.copy(boards = listOf(board.copy(lastPlannedDate = saved.lastDate)))
        assertEquals(saved, restored.confirmEndPlan(preview, now.plusDays(1), null).value())
        assertTrue(restored.previewEndPlan(board.id, yesterday, now, null).value().cancelledPlanDates.isEmpty())
        assertEquals(unavailable, restored.previewEndPlan(board.id, today, now, null))
        val changed = records.copy(boards = listOf(board.copy(lastPlannedDate = today)))
        assertEquals(unavailable, changed.confirmEndPlan(preview, now, scheduled))
        assertEquals(unavailable, PillboxRecords().confirmEndPlan(preview, now, scheduled))
        assertEquals(unavailable, restored.copy(currentBoardId = "new").confirmEndPlan(preview, now, scheduled))
    }

    @Test
    fun requiresFreshConfirmationAfterMarkingOrScheduleChanges() {
        val preview = records.previewEndPlan(board.id, yesterday, now, scheduled).value()
        val marked = records.copy(logs = records.logs + log.copy(id = "new", date = today))
        assertEquals(unavailable, marked.confirmEndPlan(preview, now, scheduled))
        assertEquals(unavailable, records.confirmEndPlan(preview, now, null))
        assertEquals(unavailable, records.confirmEndPlan(preview, now.plusHours(1), scheduled))
    }

    @Test
    fun restartingAfterTheCutoffReusesFreedDatesButNeverOverlapsHistoryOrAnotherBoard() {
        val end = PlanEnd(board.id, yesterday)
        assertFalse(records.canStartBoardAfter(end, today))
        val ended = board.copy(lastPlannedDate = yesterday)
        val saved = records.copy(boards = listOf(ended))
        assertFalse(saved.canStartBoardAfter(end, yesterday))
        assertTrue(saved.canStartBoardAfter(end, today))
        assertFalse(saved.canStartBoardAfter(end, LocalDate.MAX))
        val next = board.copy(id = "next", startDate = today.plusDays(28))
        val withNext = records.copy(boards = listOf(ended, next))
        assertTrue(withNext.canStartBoardAfter(end, today))
        assertFalse(withNext.canStartBoardAfter(end, tomorrow))
    }

    @Test
    fun cannotEndAnotherBoardOrChooseADateOutsideThisBoard() {
        assertEquals(unavailable, records.previewEndPlan("other", today, now, scheduled))
        for (date in listOf(board.startDate.minusDays(1), board.endDate.plusDays(1))) {
            assertEquals(WriteResult.Error(Reason.INVALID_RANGE), records.previewEndPlan(board.id, date, now, scheduled))
            assertTrue(runCatching { board.copy(lastPlannedDate = date) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun endedBoardKeepsThePhysicalPackButDoesNotOwnDatesAfterCutoff() {
        assertNull(board.lastPlannedDate)
        assertEquals(28, board.plannedCount)
        for (count in listOf(1, 17, 24, 25, 28)) {
            val last = checkNotNull(board.dateOf(count))
            val ended = board.copy(lastPlannedDate = last)
            assertEquals(count, ended.plannedCount)
            assertEquals(28, ended.pillCount)
            assertEquals(24, ended.activeCount)
            assertEquals(last, ended.endDate)
            assertEquals(count, ended.indexOf(last))
            assertEquals(board.kindOn(last), ended.kindOn(last))
            assertNull(ended.indexOf(last.plusDays(1)))
            assertNull(ended.kindOn(last.plusDays(1)))
            assertEquals(board.endDate, ended.dateOf(28))
        }
    }

    @Test
    fun servicePersistsCutoffAndReleasesOnlyTheUnusedDates() {
        val clock = MutableClock(now.toInstant(), now.zone)
        val store = InMemoryPillboxStore(records.copy(reminderSettings = ReminderSettings(true, scheduled.time)))
        var refreshes = 0
        val service = PillboxService(clock, store) { refreshes++ }
        val preview = service.previewEndPlan(board.id, today, scheduled).value()
        assertTrue(service.isOnMedication(tomorrow))
        assertEquals(0, refreshes)
        repeat(2) { assertEquals(preview.end, service.confirmEndPlan(preview, scheduled).value()) }
        assertEquals(1, refreshes)
        assertEquals(unavailable, service.previewBoardCorrection(board.id, yesterday))
        assertEquals(listOf(today), service.reminderPlan(today, tomorrow)!!.dates)
        assertEquals(today, service.boardView(null).slots.last().date)
        assertEquals(today, service.thumbnail(today)!!.slots.last().date)
        assertEquals(listOf(today), service.monthReview(java.time.YearMonth.from(today)).slots.map { it.date })
        assertFalse(service.isOnMedication(tomorrow))

        clock.advanceToNextMidnight()
        val restarted = PillboxService(clock, store)
        assertEquals(PillTodaySummary.NoPlanForToday, restarted.todaySummary())
        assertTrue(restarted.reminderPlan(tomorrow, tomorrow.plusDays(6))!!.dates.isEmpty())
        assertEquals(log, restarted.boardView(yesterday).slots.single { it.date == yesterday }.log)
        assertTrue(restarted.recordTaken(today, now.toOffsetDateTime()) is WriteResult.Ok)
        assertEquals(WriteResult.Error(Reason.OVERLAPPING_BOARD), restarted.startNextBoard(board.id, today))
        val next = restarted.startNextBoard(board.id, tomorrow).value()
        assertEquals(1, restarted.boardView(null).todaySlot?.index)
        assertEquals(next.id, restarted.reminderPlan(tomorrow, tomorrow)!!.boardIdsByDate[tomorrow])
        assertEquals(board.id, restarted.boardView(today).board?.id)
        assertEquals(unavailable, restarted.confirmEndPlan(preview, scheduled))
    }

    private fun <T> WriteResult<T>.value() = (this as WriteResult.Ok).value
}
