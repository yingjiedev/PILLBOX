package com.pillbox.core.model.period

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.WriteResult
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CommonSymptomTest {
    private val leap = LocalDate.of(2024, 2, 29)
    private val today = leap.plusDays(1)
    private val clock = FixedClock(Instant.parse("2024-02-29T17:00:00Z"), ZoneId.of("Asia/Shanghai"))
    private val headache = CommonSymptom.HEADACHE
    private val fatigue = CommonSymptom.FATIGUE
    private val original = PeriodRecords(
        symptoms = listOf(SymptomDay(leap, pain = PainLevel.NONE)),
        notes = mapOf(leap to PrivateNote("散步")),
        amounts = mapOf(leap to BleedingAmount.LIGHT),
    )
    private val store = InMemoryPeriodStore(original)
    private val service = PeriodService(clock, store)

    @Test
    fun repeatWritesAndRemovalDoNotChangeOtherChoicesOrCreateEmptyDays() {
        repeat(2) { assertTrue(service.setCommonSymptom(leap, headache, true) is WriteResult.Ok) }
        service.setCommonSymptom(leap, fatigue, true)
        assertEquals(setOf(headache, fatigue), store.records.value.commonSymptoms[leap])
        repeat(2) { service.setCommonSymptom(leap, headache, false) }
        assertEquals(setOf(fatigue), store.records.value.commonSymptoms[leap])
        service.setCommonSymptom(leap, fatigue, false)
        assertEquals(original, store.records.value)
    }

    @Test
    fun monthCountsUnionOfDatesAndIncludesHiddenHistoryOnlyInItsOwnMonth() {
        val before = leap.minusDays(1)
        for (date in listOf(before, leap, today)) service.setCommonSymptom(date, headache, true)
        service.setCommonPreferences(CommonSymptomPreferences(CommonSymptom.entries.reversed(), emptySet()))
        val records = store.records.value
        val feb = records.reviewMonth(YearMonth.from(leap), today)
        assertEquals(setOf(before, leap), feb.recordedDates)
        assertEquals(listOf(leap, before), feb.matchingDates(headache))
        assertEquals(listOf(today), records.reviewMonth(YearMonth.from(today), today).matchingDates(headache))
        assertEquals(original.symptoms, feb.symptomDays)
        service.onDataCleared()
        assertEquals(PeriodRecords(), store.records.value)
    }

    @Test
    fun clockRollbackNeverReassignsAnExistingLocalDate() {
        service.setCommonSymptom(today, headache, true)
        val west = PeriodService(FixedClock(clock.now(), ZoneId.of("Pacific/Honolulu")), store)
        assertTrue(west.setCommonSymptom(today, fatigue, true) is WriteResult.Error)
        west.setCommonSymptom(leap, fatigue, true)
        assertEquals(mapOf(today to setOf(headache), leap to setOf(fatigue)), store.records.value.commonSymptoms)
    }

    @Test
    fun invalidOrderAndRejectedSavesDoNotPublishChanges() {
        val wrong = CommonSymptomPreferences(CommonSymptom.entries.dropLast(1) + headache)
        assertTrue(service.setCommonPreferences(wrong) is WriteResult.Error)
        val retryable = object : PeriodStore by store {
            var reject = true
            override fun save(records: PeriodRecords) = !reject && store.save(records)
        }
        val client = PeriodService(clock, retryable)
        val preferences = CommonSymptomPreferences(visible = emptySet())
        assertTrue(client.setCommonPreferences(preferences) is WriteResult.Error)
        assertTrue(client.setCommonSymptom(leap, fatigue, true) is WriteResult.Error)
        assertSame(original, store.records.value)
        retryable.reject = false
        repeat(2) {
            assertTrue(client.setCommonSymptom(leap, fatigue, true) is WriteResult.Ok)
            assertTrue(client.setCommonPreferences(preferences) is WriteResult.Ok)
        }
        assertEquals(original.copy(commonSymptoms = mapOf(leap to setOf(fatigue)), commonPreferences = preferences),
            store.records.value)
    }
}
