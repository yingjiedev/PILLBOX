package com.pillbox.core.model.today

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FakeFocusStore
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.PeriodStore
import com.pillbox.core.model.period.PrivateNote
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.store.StorageState
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DayReviewTest {
    private val clock = FixedClock(Instant.parse("2027-01-01T01:00:00Z"), ZoneId.of("Asia/Shanghai"))
    private val today = clock.today()
    private val previous = today.minusDays(1)
    private val boards = listOf(
        PillBoard("old", today.minusDays(28), createdAt = Instant.EPOCH),
        PillBoard("new", today, createdAt = clock.now()),
    )
    private val pillbox = PillboxService(clock, InMemoryPillboxStore(PillboxRecords(boards, "new")))
    private val store = InMemoryPeriodStore()
    private val period = PeriodService(clock, store)
    private val sessions = FakeFocusStore()
    private val focus = FocusService(clock, sessions)
    private fun read() = reviewDay(previous, pillbox, period, focus, today)

    @Test
    fun looksUpTheOriginalBoardAcrossNewYearAndRereadsCorrections() {
        val prior = (read().medication as PillTodaySummary.Configured).state
        assertEquals("old", prior.boardId)
        assertEquals(28, prior.pillIndex)
        assertEquals(PillRecordState.NotRecorded, prior.record)
        pillbox.markNotTaken("old", previous)
        assertEquals(PillRecordState.NotTaken, (read().medication as PillTodaySummary.Configured).state.record)
        val next = reviewDay(today, pillbox, period, focus, today).medication as PillTodaySummary.Configured
        assertEquals("new", next.state.boardId)
        assertEquals(PillRecordState.NotRecorded, next.state.record)
    }

    @Test
    fun crossMidnightFocusCountsOnceOnTheOriginalDate() {
        val start = Instant.parse("2026-12-31T15:50:00Z")
        val session = FocusSession("a", previous, start, 480, start.plusSeconds(1500), 1500, FocusStatus.COMPLETED)
        sessions.save(session)
        sessions.save(session.copy(id = "b", status = FocusStatus.CANCELLED))
        assertEquals(1500, read().focus?.totalSeconds)
        assertEquals(1, read().focus?.sessionCount)
        assertEquals(0, reviewDay(today, pillbox, period, focus, today).focus?.sessionCount)
        sessions.delete(session.id)
        assertEquals(0, read().focus?.totalSeconds)
    }

    @Test
    fun overlappingRangesUseLatestStartAndRetainedAmountDoesNotRecreateBleeding() {
        val sample = "在窗边读书"
        val input = PeriodRecords(
            periods = listOf(BleedingPeriod("a", previous.minusDays(3)), BleedingPeriod("b", previous.minusDays(1))),
            symptoms = listOf(SymptomDay(previous, pain = PainLevel.MILD)),
            amounts = mapOf(previous to BleedingAmount.LIGHT),
            notes = mapOf(previous to PrivateNote(sample)),
        )
        store.save(input)
        val result = checkNotNull(read().period)
        assertEquals(2, result.bleedingDay)
        assertEquals(PainLevel.MILD, result.symptoms?.pain)
        assertTrue(result.hasNote)
        assertFalse(result.toString().contains(sample))
        assertSame(input, store.records.value)
        store.save(input.copy(periods = emptyList()))
        assertNull(read().period?.bleedingDay)
        assertEquals(BleedingAmount.LIGHT, read().period?.amount)
        assertFalse(checkNotNull(reviewDay(today.plusDays(1), pillbox, period, focus, today).period).hasNote)
    }

    @Test
    fun failedReadDoesNotLookLikeEmptyHistoryOrBlockOtherModules() {
        val state = MutableStateFlow(StorageState.LOAD_FAILED)
        val recovered = PeriodService(clock, object : PeriodStore by store {
            override val storageState = state
        })
        val partial = reviewDay(previous, pillbox, recovered, focus, today)
        assertNull(partial.period)
        assertNotNull(partial.medication)
        assertNotNull(partial.focus)
        state.value = StorageState.SAVED
        assertNotNull(reviewDay(previous, pillbox, recovered, focus, today).period)
    }
}
