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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannedBoardTest {
    private val today = LocalDate.of(2027, 12, 30)
    private val now = Instant.parse("2027-12-30T02:00:00.123456Z")
    private val current = PillBoard("current", today.minusDays(26), createdAt = Instant.EPOCH)
    private val previous = current.copy(id = "history", startDate = current.startDate.minusDays(28))
    private val start = LocalDate.of(2028, 1, 1)
    private val log = MedicationLog("old", previous.id, previous.endDate, Instant.parse("2027-12-03T15:59:30Z"), 480)
    private val records = PillboxRecords(
        boards = listOf(previous, current),
        currentBoardId = current.id,
        logs = listOf(log),
        reminderSettings = ReminderSettings(true, LocalTime.of(21, 0)),
    )
    private val unavailable = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)

    @Test
    fun switchingOnCreatesOneAdjacentBoardAndSwitchingOffOnlyRemovesThatBoard() {
        assertNull(records.plannedBoard(today))
        assertSame(records, records.rollContinuous(start.plusMonths(6), now))
        val saved = enable()
        val next = checkNotNull(saved.plannedBoard(today)).next
        assertEquals(start, next.startDate)
        assertEquals(start.plusDays(27), next.endDate)
        assertEquals(Instant.ofEpochMilli(now.toEpochMilli()), next.createdAt)
        assertEquals(records.copy(boards = records.boards + next), saved)
        assertSame(saved, saved.setContinuous(current.id, true, today, now.plusSeconds(5)).value())
        val cancelled = saved.setContinuous(current.id, false, today, now).value()
        assertEquals(records, cancelled)
        assertSame(cancelled, cancelled.setContinuous(current.id, false, today, now).value())
        val reenabled = cancelled.setContinuous(current.id, true, today, now.plusSeconds(10)).value()
        assertEquals(next.id, reenabled.plannedBoard(today)?.next?.id)
        assertTrue(cancelled.plannedReminderDates(today, start, start.plusDays(6)).isEmpty())
    }

    @Test
    fun newYearMidnightPromotesOnceAndOldSwitchCannotDeleteTheActivatedBoard() {
        val clock = MutableClock(Instant.parse("2027-12-31T15:59:59Z"), ZoneId.of("Asia/Shanghai"))
        val saved = records.setContinuous(current.id, true, clock.today(), clock.now()).value()
        val next = checkNotNull(saved.plannedBoard(clock.today())).next
        assertSame(saved, saved.rollContinuous(clock.today(), clock.now()))
        clock.advanceToNextMidnight()
        assertEquals(start, clock.today())
        assertEquals(unavailable, saved.setContinuous(current.id, false, clock.today(), clock.now()))
        val active = saved.rollContinuous(clock.today(), clock.now())
        val plan = checkNotNull(active.plannedBoard(start))
        assertEquals(next, plan.current)
        assertEquals(next.id, active.currentBoardId)
        assertEquals(next.endDate.plusDays(1), plan.next.startDate)
        assertSame(active, active.rollContinuous(start, now))
        assertEquals(unavailable, active.setContinuous(current.id, false, start, now))
        val stopped = active.setContinuous(next.id, false, start, now).value()
        assertEquals(saved.copy(currentBoardId = next.id), stopped)
        assertSame(stopped, stopped.rollContinuous(plan.next.startDate, now))
    }

    @Test
    fun offlineRestartFillsAllMissingBoardsIncludingLeapDayWithoutInventingLogs() {
        val saved = enable()
        val restart = saved.copy(boards = saved.boards.reversed())
        val resumed = start.plusDays(28L * 5 + 7)
        val rolled = restart.rollContinuous(resumed, now.plusSeconds(15_000_000))
        val plan = checkNotNull(rolled.plannedBoard(resumed))
        assertEquals(8, plan.current.indexOf(resumed))
        assertEquals(resumed.plusDays(21), plan.next.startDate)
        assertEquals(listOf(plan.next), rolled.boards.filter { it.startDate > resumed })
        assertEquals((0L..6L).map { start.plusDays(it * 28) }, rolled.boards.map { it.startDate }.filter { it >= start }.sorted())
        assertEquals(rolled.boards.size, rolled.boards.distinctBy { it.id }.size)
        val leapDay = LocalDate.of(2028, 2, 29)
        assertEquals(4, rolled.boards.single { it.indexOf(leapDay) != null }.indexOf(leapDay))
        assertSame(log, rolled.logs.single())
        assertEquals(records.reminderSettings, rolled.reminderSettings)
        assertSame(rolled, rolled.rollContinuous(resumed, now))
    }

    @Test
    fun projectedReminderOwnersMatchIncrementalRollAndLatePersistenceWithDifferentTimestamps() {
        val saved = enable()
        val resumed = start.plusDays(28 * 3L + 26)
        val through = resumed.plusDays(6)
        val preview = checkNotNull(saved.plannedBoard(resumed))
        val projected = saved.plannedReminderDates(resumed, today, through)
        assertEquals(List(2) { preview.current.id } + List(5) { preview.next.id }, projected.values.toList())
        var incremental = saved
        repeat(4) { index ->
            incremental = incremental.rollContinuous(start.plusDays(index * 28L), now.plusSeconds(index.toLong()))
        }
        val late = saved.rollContinuous(resumed, now.plusSeconds(10_000_000))
        assertEquals(incremental.boards.map { it.id }, late.boards.map { it.id })
        assertNotEquals(incremental.boards.last().createdAt, late.boards.last().createdAt)
        assertEquals(projected, late.plannedReminderDates(resumed, resumed, through))
        assertEquals(projected, incremental.plannedReminderDates(resumed, resumed, through))
    }

    @Test
    fun timeZoneRollbackNeverRevertsThePointerOrReschedulesOlderHistory() {
        val instant = Instant.parse("2027-12-31T16:00:00Z")
        val shanghai = instant.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate()
        val losAngeles = instant.atZone(ZoneId.of("America/Los_Angeles")).toLocalDate()
        val saved = enable()
        assertSame(saved, saved.rollContinuous(losAngeles, instant))
        val active = saved.rollContinuous(shanghai, instant)
        assertSame(active, active.rollContinuous(losAngeles, instant))
        assertEquals(active.currentBoardId, active.plannedBoard(losAngeles)?.current?.id)
        assertEquals(
            mapOf(losAngeles to current.id, shanghai to active.currentBoardId),
            active.plannedReminderDates(losAngeles, today, shanghai),
        )
        assertEquals(mapOf(shanghai to active.currentBoardId), active.plannedReminderDates(today, today, shanghai))
        assertSame(log, active.logs.single())
    }

    @Test
    fun completingADateOnlySuppressesThatBoardAndDateInsideTheRequestedWindow() {
        val saved = enable()
        val next = checkNotNull(saved.plannedBoard(today)).next
        val dose = log.copy(id = "today", boardId = current.id, date = today)
        val withLog = saved.copy(logs = saved.logs + dose)
        assertEquals(
            mapOf(current.endDate to current.id, start to next.id),
            withLog.plannedReminderDates(today, previous.startDate, start),
        )
        assertEquals(mapOf(start to next.id), withLog.plannedReminderDates(today, start, start))
        assertTrue(withLog.plannedReminderDates(today, start, current.endDate).isEmpty())
        val unexpected = dose.copy(id = "unexpected", boardId = next.id, date = start)
        val withFutureLog = withLog.copy(logs = withLog.logs + unexpected)
        assertEquals(unavailable, withFutureLog.setContinuous(current.id, false, today, now))
        assertTrue(withFutureLog.plannedReminderDates(today, start, start).isEmpty())
    }

    @Test
    fun explicitEndEvenOnLastPillAndAlreadyExpiredPlansNeverOptInRetroactively() {
        for (cutoff in listOf(today, current.endDate)) {
            val ended = current.copy(lastPlannedDate = cutoff)
            val source = records.copy(boards = listOf(previous, ended))
            assertEquals(unavailable, source.setContinuous(current.id, true, today, now))
            val leftover = source.copy(boards = source.boards + enable().boards.last())
            assertNull(leftover.plannedBoard(today))
            assertSame(leftover, leftover.rollContinuous(start, now))
            assertTrue(leftover.plannedReminderDates(today, cutoff.plusDays(1), start.plusDays(7)).isEmpty())
        }
        assertEquals(unavailable, records.setContinuous(current.id, true, start, now))
        assertEquals(unavailable, records.setContinuous(previous.id, true, today, now))
        assertEquals(unavailable, PillboxRecords().setContinuous(current.id, true, today, now))
    }

    @Test
    fun overlapGapAmbiguousSuccessorsAndDuplicateIdsDoNotRewriteExistingBoards() {
        val next = enable().boards.last()
        for (later in listOf(
            listOf(next.copy(startDate = current.endDate)),
            listOf(next.copy(startDate = start.plusDays(1))),
            listOf(next, next.copy(id = "another", startDate = next.endDate.plusDays(1))),
        )) {
            val invalid = records.copy(boards = records.boards + later)
            assertNull(invalid.plannedBoard(today))
            assertTrue(invalid.setContinuous(current.id, true, today, now) is WriteResult.Error)
            assertTrue(invalid.setContinuous(current.id, false, today, now) is WriteResult.Error)
            assertSame(invalid, invalid.rollContinuous(start.plusMonths(2), now))
        }
        val collision = records.copy(boards = listOf(previous.copy(id = next.id), current))
        assertEquals(unavailable, collision.setContinuous(current.id, true, today, now))
    }

    @Test
    fun invalidCalendarExtremesCannotOverflowOrCreateAPartialSeries() {
        val enabled = enable()
        val invalid = WriteResult.Error(Reason.INVALID_BOARD_START)
        for (extreme in listOf(LocalDate.MIN, LocalDate.MAX)) {
            assertSame(enabled, enabled.rollContinuous(extreme, now))
            assertTrue(enabled.plannedReminderDates(extreme, extreme, extreme).isEmpty())
            assertEquals(invalid, records.setContinuous(current.id, true, extreme, now))
            val bad = records.copy(boards = listOf(current.copy(startDate = extreme)))
            assertEquals(invalid, bad.setContinuous(current.id, true, today, now))
        }
        assertSame(enabled, enabled.rollContinuous(LocalDate.of(9999, 12, 31), now))
    }

    private fun enable() = records.setContinuous(current.id, true, today, now).value()
    private fun <T> WriteResult<T>.value(): T = (this as WriteResult.Ok).value
}
