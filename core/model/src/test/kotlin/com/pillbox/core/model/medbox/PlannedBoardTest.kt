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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannedBoardTest {
    private val today = LocalDate.of(2027, 12, 30)
    private val current = PillBoard("current", today.minusDays(26), createdAt = Instant.EPOCH)
    private val previous = current.copy(id = "history", startDate = current.startDate.minusDays(28))
    private val next = PillBoard("next", LocalDate.of(2028, 1, 1), createdAt = Instant.parse("2027-12-30T03:00:00Z"))
    private val plan = PlannedBoard(current, next)
    private val oldLog = MedicationLog("old", previous.id, previous.endDate, Instant.parse("2027-12-03T15:59:30Z"), 480)
    private val records = PillboxRecords(
        boards = listOf(previous, current),
        currentBoardId = current.id,
        logs = listOf(oldLog),
        reminderSettings = ReminderSettings(true, LocalTime.of(21, 0)),
    )
    private val unavailable = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)

    @Test
    fun earlyConfirmationDoesNotSwitchTodayOrReplaceThePreviousBoard() {
        val saved = records.confirmPlannedBoard(plan, today).value()
        assertEquals(records.copy(boards = records.boards + next), saved)
        assertEquals(plan, saved.plannedBoard(today))
        assertEquals(0L, plan.gapDays)
        assertNull(plan.gap)
        assertSame(saved, saved.confirmPlannedBoard(plan, today).value())
        assertSame(saved, saved.advancePlannedBoard(current.endDate))
        assertSame(oldLog, saved.logs.single())
        assertEquals(current.id, saved.plannedReminderDates(today, today, today)[today])
        val activated = saved.advancePlannedBoard(next.startDate)
        assertSame(activated, activated.confirmPlannedBoard(plan, next.startDate).value())
        assertEquals(saved.copy(currentBoardId = next.id), activated)
    }

    @Test
    fun changingAndCancellingFutureDatesRequireTheOriginalPreview() {
        val saved = records.confirmPlannedBoard(plan, today).value()
        val changed = plan.copy(next = next.copy(startDate = next.startDate.plusDays(3)))
        assertEquals(unavailable, saved.confirmPlannedBoard(changed, today))
        val edited = saved.confirmPlannedBoard(changed, today, replacing = next).value()
        assertEquals(3L, changed.gapDays)
        assertEquals(next.startDate..next.startDate.plusDays(2), changed.gap)
        assertEquals(records.copy(boards = records.boards + changed.next), edited)
        assertSame(edited, edited.confirmPlannedBoard(changed, today, replacing = next).value())
        assertEquals(unavailable, edited.cancelPlannedBoard(plan, today))
        assertEquals(unavailable, edited.confirmPlannedBoard(plan, today, replacing = next))
        assertEquals(unavailable, edited.confirmPlannedBoard(plan, today))
        val cancelled = edited.cancelPlannedBoard(changed, today).value()
        assertEquals(records, cancelled)
        assertSame(cancelled, cancelled.cancelPlannedBoard(changed, today).value())
        assertEquals(unavailable, cancelled.confirmPlannedBoard(changed, today, replacing = next))
        assertTrue(cancelled.plannedReminderDates(today, next.startDate, next.endDate).isEmpty())
    }

    @Test
    fun localMidnightAndOfflineRestartPromoteOnceEvenAfterMissingTheEntirePack() {
        val clock = MutableClock(Instant.parse("2027-12-31T15:59:59Z"), ZoneId.of("Asia/Shanghai"))
        val saved = records.confirmPlannedBoard(plan, clock.today()).value()
        val restart = saved.copy(boards = saved.boards.reversed())
        assertSame(restart, restart.advancePlannedBoard(clock.today()))
        clock.advanceToNextMidnight()
        assertEquals(next.startDate, clock.today())
        val active = restart.advancePlannedBoard(clock.today())
        assertEquals(next.id, active.currentBoardId)
        assertEquals(1, next.indexOf(clock.today()))
        assertNull(active.plannedBoard(clock.today()))
        assertSame(active, active.advancePlannedBoard(clock.today()))
        assertEquals(active, restart.advancePlannedBoard(next.endDate.plusMonths(1)))
        assertEquals(unavailable, restart.cancelPlannedBoard(plan, clock.today()))
        val changed = plan.copy(next = next.copy(startDate = next.startDate.plusDays(1)))
        assertEquals(unavailable, restart.confirmPlannedBoard(changed, clock.today(), replacing = next))
        assertEquals(unavailable, active.cancelPlannedBoard(plan, clock.today()))
    }

    @Test
    fun timeZoneRollbackKeepsTheActivatedPointerAndOnlyTheLastDayOfThePreviousBoard() {
        val moment = Instant.parse("2027-12-31T16:00:00Z")
        val shanghai = moment.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate()
        val losAngeles = moment.atZone(ZoneId.of("America/Los_Angeles")).toLocalDate()
        val saved = records.confirmPlannedBoard(plan, today).value()
        assertSame(saved, saved.advancePlannedBoard(losAngeles))
        val active = saved.advancePlannedBoard(shanghai)
        assertSame(active, active.advancePlannedBoard(losAngeles))
        assertNull(active.plannedBoard(losAngeles))
        assertEquals(unavailable, active.cancelPlannedBoard(plan, losAngeles))
        assertEquals(
            mapOf(losAngeles to current.id, shanghai to next.id),
            active.plannedReminderDates(losAngeles, today, shanghai),
        )
        assertEquals(mapOf(shanghai to next.id), active.plannedReminderDates(today, today, shanghai))
        assertSame(oldLog, active.logs.single())
    }

    @Test
    fun crossBoardReminderWindowExcludesLoggedDatesGapsAndOutOfWindowDates() {
        val logged = oldLog.copy(id = "taken", boardId = current.id, date = today)
        val source = records.copy(logs = records.logs + logged)
        val delayed = plan.copy(next = next.copy(startDate = next.startDate.plusDays(1)))
        val saved = source.confirmPlannedBoard(delayed, today).value()
        val start = delayed.next.startDate
        assertEquals(
            listOf(current.endDate to current.id, start to next.id, start.plusDays(1) to next.id),
            saved.plannedReminderDates(today, previous.startDate, start.plusDays(1)).toList(),
        )
        assertEquals(emptyMap<LocalDate, String>(), saved.plannedReminderDates(today, start, current.endDate))
        assertEquals(mapOf(start to next.id), saved.plannedReminderDates(today, start, start))
        assertEquals(28, saved.plannedReminderDates(start, today, LocalDate.MAX).size)
        assertTrue(saved.plannedReminderDates(delayed.next.endDate.plusDays(1), today, LocalDate.MAX).isEmpty())
    }

    @Test
    fun earlyCutoffLeavesLeapDayAvailableAndTheirPhysicalPillDatesCanOverlap() {
        val leapDay = LocalDate.of(2028, 2, 29)
        val cutoff = leapDay.minusDays(1)
        val ended = current.copy(startDate = cutoff.minusDays(3), lastPlannedDate = cutoff)
        val source = records.copy(boards = listOf(previous, ended))
        val upcoming = PlannedBoard(ended, next.copy(startDate = leapDay))
        val saved = source.confirmPlannedBoard(upcoming, cutoff).value()
        assertNull(upcoming.gap)
        assertEquals(
            mapOf(cutoff to ended.id, leapDay to next.id, LocalDate.of(2028, 3, 1) to next.id),
            saved.plannedReminderDates(cutoff, cutoff, leapDay.plusDays(1)),
        )
        assertEquals(WriteResult.Error(Reason.OVERLAPPING_BOARD), source.confirmPlannedBoard(
            upcoming.copy(next = upcoming.next.copy(startDate = cutoff)), cutoff,
        ))
    }

    @Test
    fun rejectsOverlapsOverflowMissingCurrentAndIdCollisions() {
        for (date in listOf(previous.startDate, current.startDate, current.endDate)) {
            assertEquals(
                WriteResult.Error(Reason.OVERLAPPING_BOARD),
                records.confirmPlannedBoard(plan.copy(next = next.copy(startDate = date)), today),
            )
        }
        val invalid = WriteResult.Error(Reason.INVALID_BOARD_START)
        assertEquals(invalid, records.confirmPlannedBoard(plan, next.startDate))
        assertEquals(invalid, records.confirmPlannedBoard(plan.copy(next = next.copy(startDate = LocalDate.MAX)), today))
        assertEquals(unavailable, PillboxRecords().confirmPlannedBoard(plan, today))
        assertEquals(unavailable, records.confirmPlannedBoard(plan.copy(next = next.copy(id = previous.id)), today))
        assertEquals(unavailable, records.confirmPlannedBoard(plan.copy(current = previous), today))
        val corrected = records.copy(boards = listOf(previous, current.copy(startDate = current.startDate.plusDays(1))))
        assertEquals(unavailable, corrected.confirmPlannedBoard(plan, today))
    }

    @Test
    fun aBoardWithRecordsCannotBeRescheduledOrRemoved() {
        val saved = records.confirmPlannedBoard(plan, today).value()
        val logged = oldLog.copy(id = "preserved", boardId = next.id, date = next.startDate)
        val withLog = saved.copy(logs = saved.logs + logged)
        val edit = plan.copy(next = next.copy(startDate = next.startDate.plusDays(1)))
        assertEquals(unavailable, withLog.confirmPlannedBoard(edit, today, replacing = next))
        assertEquals(unavailable, withLog.cancelPlannedBoard(plan, today))
        assertTrue(withLog.plannedReminderDates(today, next.startDate, next.startDate).isEmpty())
        assertSame(logged, withLog.advancePlannedBoard(next.startDate).logs.last())
    }

    private fun <T> WriteResult<T>.value(): T = (this as WriteResult.Ok).value
}
