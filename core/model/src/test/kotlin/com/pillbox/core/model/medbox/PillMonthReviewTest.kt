package com.pillbox.core.model.medbox

import com.pillbox.core.model.clock.FixedClock
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PillMonthReviewTest {
    private val store = InMemoryPillboxStore()
    private val december = YearMonth.of(2026, 12)
    private val shanghai = ZoneId.of("Asia/Shanghai")

    @Test
    fun acrossBoardsWithGapAndNewYearOnlyPlannedDatesCount() {
        val clock = FixedClock(Instant.parse("2026-12-25T04:00:00Z"), shanghai)
        val service = PillboxService(clock, store)
        service.createBoard(december.atDay(22), 28)
        val lastDay = FixedClock(Instant.parse("2026-12-22T04:00:00Z"), shanghai)
        PillboxService(lastDay, store).markTaken(december.atDay(22))
        val previous = store.records.value.boards.single()
        service.startNextBoard(previous.id, december.atDay(24))
        val result = service.monthReview(december)
        assertEquals(1, result.recordedDays)
        assertEquals(23, result.unrecordedDays)
        assertEquals(6, result.futureDays)
        assertFalse(result.slots.any { it.date == december.atDay(23) })
        assertEquals(PillKind.PLACEBO, result.slots[21].kind)
        assertFalse(result.slots[21].editable)
        assertTrue(result.slots[22].editable)
        assertEquals(1, result.slots[22].index)
        assertEquals(20, service.monthReview(december.plusMonths(1)).futureDays)
        assertTrue(service.monthReview(december.minusYears(1)).slots.isEmpty())
        service.onDataCleared()
        assertTrue(service.monthReview(december).slots.isEmpty())
    }

    @Test
    fun leapDayStaysInFebruaryAfterCorrectionAndZoneChange() {
        val now = Instant.parse("2028-03-01T01:00:00Z")
        val service = PillboxService(FixedClock(now, shanghai), store)
        val leap = LocalDate.parse("2028-02-29")
        val february = YearMonth.from(leap)
        service.createBoard(leap, 10)
        service.recordTaken(leap, OffsetDateTime.parse("2028-02-29T18:00:00+08:00"))
        service.recordTaken(leap, OffsetDateTime.parse("2028-03-01T00:05:00+08:00"))
        val result = service.monthReview(february)
        assertEquals(1, result.recordedDays)
        assertEquals(9, result.unrecordedDays)
        assertEquals(0, service.monthReview(february.plusMonths(1)).recordedDays)
        val west = PillboxService(FixedClock(now, ZoneId.of("America/Los_Angeles")), store)
        assertEquals(result.slots, west.monthReview(february).slots)
        assertEquals(18, west.monthReview(february.plusMonths(1)).futureDays)
        west.undo(leap)
        assertEquals(10, service.monthReview(february).unrecordedDays)
    }
}
