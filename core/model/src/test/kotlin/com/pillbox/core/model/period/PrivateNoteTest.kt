package com.pillbox.core.model.period

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.WriteResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateNoteTest {
    private val day = LocalDate.of(2024, 2, 29)
    private val instant = Instant.parse("2024-02-28T17:00:00Z")
    private val clock = FixedClock(instant, ZoneId.of("Asia/Shanghai"))
    private val store = InMemoryPeriodStore()
    private val service = PeriodService(clock, store)
    private val sample = "傍晚散步\n带了一本书"

    @Test
    fun standaloneNoteSurvivesTimeZoneRollbackAndDoesNotAffectEstimates() {
        val before = service.estimate()
        assertTrue(service.setNote(day, "  $sample  ") is WriteResult.Ok)
        val west = PeriodService(FixedClock(instant, ZoneId.of("Pacific/Honolulu")), store)
        assertTrue(west.setNote(day.minusDays(1), "第二条") is WriteResult.Ok)
        assertEquals(sample, west.observeRecords().value.notes[day]?.text)
        assertEquals(before, service.estimate())
        assertTrue(west.setNote(day, null) is WriteResult.Ok)
        assertEquals(mapOf(day.minusDays(1) to PrivateNote("第二条")), store.records.value.notes)
    }

    @Test
    fun blankDraftAndFutureDayDoNotWriteAndOnlyExplicitDeletionClears() {
        assertTrue(service.setNote(day, sample) is WriteResult.Ok)
        val saved = store.records.value
        assertTrue(service.setNote(day, " \n ") is WriteResult.Error)
        assertTrue(service.setNote(day.plusDays(1), sample) is WriteResult.Error)
        assertTrue(service.setNote(day, sample) is WriteResult.Ok)
        assertSame(saved, store.records.value)
        assertTrue(service.setNote(day, "修订") is WriteResult.Ok)
        assertEquals(mapOf(day to PrivateNote("修订")), store.records.value.notes)
        repeat(2) { assertTrue(service.setNote(day, null) is WriteResult.Ok) }
        assertEquals(PeriodRecords(), store.records.value)
    }

    @Test
    fun notesSurviveRemovalOfOverlappingPeriodAndAmountButNotGlobalClear() {
        val range = BleedingPeriod("leap", day, day)
        assertTrue(service.upsertPeriod(range) is WriteResult.Ok)
        assertTrue(service.setAmount(day, BleedingAmount.LIGHT) is WriteResult.Ok)
        val preview = checkNotNull(service.previewPeriodChange(range.id, null))
        assertTrue(service.setNote(day, sample) is WriteResult.Ok)
        assertTrue(service.confirmPeriodChange(preview, removeUncovered = true) is WriteResult.Ok)
        assertEquals(PeriodRecords(notes = mapOf(day to PrivateNote(sample))), store.records.value)
        service.onDataCleared()
        assertEquals(PeriodRecords(), store.records.value)
    }

    @Test
    fun rejectedWriteCanBeRetriedWithoutLeakingToDiagnosticStrings() {
        var reject = true
        val unreliable = object : PeriodStore by store {
            override fun save(records: PeriodRecords): Boolean = !reject && store.save(records)
        }
        val retryable = PeriodService(clock, unreliable)
        assertTrue(retryable.setNote(day, sample) is WriteResult.Error)
        assertTrue(store.records.value.notes.isEmpty())
        reject = false
        assertTrue(retryable.setNote(day, sample) is WriteResult.Ok)
        assertEquals(sample, store.records.value.notes.getValue(day).text)
        assertFalse(store.records.value.toString().contains(sample))
    }
}
