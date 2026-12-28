package com.pillbox.core.model.period

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.levels
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeriodSymptomBreakdownTest {
    @Test
    fun `S6 每项单独计数并保留零天选项`() {
        val noPain = SymptomDay(LocalDate.of(2026, 12, 7), pain = PainLevel.NONE)
        val full = SymptomDay(
            LocalDate.of(2026, 12, 8),
            pain = PainLevel.MILD,
            mood = MoodLevel.CALM,
            energy = EnergyLevel.LOW,
            sleep = SleepLevel.NORMAL,
        )
        val moodOnly = SymptomDay(LocalDate.of(2026, 12, 9), mood = MoodLevel.LOW)
        val previous = SymptomDay(LocalDate.of(2026, 11, 30), pain = PainLevel.MODERATE)
        val blank = SymptomDay(LocalDate.of(2026, 12, 6))
        val today = moodOnly.date
        val records = PeriodRecords(symptoms = listOf(full, blank, moodOnly, previous, noPain))
        val review = records.reviewMonth(YearMonth.from(today), today)

        assertEquals(listOf(noPain, full, moodOnly), review.symptomDays)
        val breakdown = review.symptomBreakdown
        assertEquals(SymptomField.entries, breakdown.map { it.field })
        assertEquals(listOf(2, 2, 1, 1), breakdown.map { it.filledDays })
        assertEquals(
            listOf(listOf(1, 1, 0, 0), listOf(1, 1, 0), listOf(0, 0, 1), listOf(0, 1, 0)),
            breakdown.map { it.daysByLevel.values.toList() },
        )
        for ((field, daysByLevel) in breakdown) {
            assertEquals(field.levels(), daysByLevel.keys.toList())
            for ((level, count) in daysByLevel) {
                assertEquals(count, review.matchingSymptomDays(field, level).size)
            }
        }
        assertEquals(listOf(noPain), review.matchingSymptomDays(SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE)))
        assertEquals(listOf(full), review.matchingSymptomDays(SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MILD)))
        val moderate = SymptomLevel.Pain(PainLevel.MODERATE)
        assertTrue(review.matchingSymptomDays(SymptomField.PAIN, moderate).isEmpty())
        val november = records.reviewMonth(YearMonth.from(previous.date), today)
        assertEquals(listOf(previous), november.matchingSymptomDays(SymptomField.PAIN, moderate))
    }

    @Test
    fun `跨年和闰日按本地月份筛选并按日期升序`() {
        val mild = SymptomLevel.Pain(PainLevel.MILD)
        val decemberEnd = LocalDate.of(2027, 12, 31)
        val januaryStart = LocalDate.of(2028, 1, 1)
        val februaryStart = LocalDate.of(2028, 2, 1)
        val leapDay = LocalDate.of(2028, 2, 29)
        val marchStart = LocalDate.of(2028, 3, 1)
        val records = PeriodRecords(
            symptoms = listOf(marchStart, leapDay, januaryStart, decemberEnd, februaryStart, leapDay)
                .map { SymptomDay(it, pain = PainLevel.MILD) },
        )

        val datesByMonth = listOf(listOf(decemberEnd), listOf(januaryStart), listOf(februaryStart, leapDay), listOf(marchStart))
        for (dates in datesByMonth) {
            val review = records.reviewMonth(YearMonth.from(dates.first()), marchStart)
            assertEquals(dates, review.matchingSymptomDays(SymptomField.PAIN, mild).map { it.date })
            assertEquals(dates.size, review.symptomBreakdown.first().daysByLevel.getValue(mild))
        }
    }

    @Test
    fun `更正和依次清空各项后按最新快照重算`() {
        val date = LocalDate.of(2026, 12, 8)
        val initial = SymptomDay(date, pain = PainLevel.MILD, mood = MoodLevel.CALM)
        val store = InMemoryPeriodStore(PeriodRecords(symptoms = listOf(initial)))
        val clock = FixedClock(Instant.parse("2026-12-08T09:30:00+08:00"), ZoneId.of("Asia/Shanghai"))
        val service = PeriodService(clock, store)
        val mild = SymptomLevel.Pain(PainLevel.MILD)
        val noPain = SymptomLevel.Pain(PainLevel.NONE)
        val calm = SymptomLevel.Mood(MoodLevel.CALM)
        fun review() = service.observeRecords().value.reviewMonth(YearMonth.from(date), clock.today())

        assertEquals(listOf(initial), review().matchingSymptomDays(SymptomField.PAIN, mild))
        assertEquals(WriteResult.Ok(Unit), service.setSymptom(date, SymptomField.PAIN, noPain))
        val corrected = review()
        assertTrue(corrected.matchingSymptomDays(SymptomField.PAIN, mild).isEmpty())
        val correctedDay = initial.copy(pain = PainLevel.NONE)
        assertEquals(listOf(correctedDay), corrected.matchingSymptomDays(SymptomField.PAIN, noPain))
        val painCounts = corrected.symptomBreakdown.first().daysByLevel
        assertEquals(0, painCounts.getValue(mild))
        assertEquals(1, painCounts.getValue(noPain))

        assertEquals(WriteResult.Ok(Unit), service.setSymptom(date, SymptomField.PAIN, null))
        val moodOnly = review()
        assertEquals(listOf(0, 1, 0, 0), moodOnly.symptomBreakdown.map { it.filledDays })
        assertEquals(listOf(initial.copy(pain = null)), moodOnly.matchingSymptomDays(SymptomField.MOOD, calm))

        assertEquals(WriteResult.Ok(Unit), service.setSymptom(date, SymptomField.MOOD, null))
        val empty = review()
        assertTrue(empty.symptomDays.isEmpty())
        assertTrue(empty.matchingSymptomDays(SymptomField.MOOD, calm).isEmpty())
        assertEquals(listOf(0, 0, 0, 0), empty.symptomBreakdown.map { it.filledDays })
    }

    @Test
    fun `只有出血记录时快记选项都是零天`() {
        val date = LocalDate.of(2026, 12, 7)
        val records = PeriodRecords(periods = listOf(BleedingPeriod("bleeding", date)))
        val review = records.reviewMonth(YearMonth.from(date), date)

        assertEquals(setOf(date), review.bleedingByDate.keys)
        assertTrue(review.symptomDays.isEmpty())
        assertEquals(SymptomField.entries, review.symptomBreakdown.map { it.field })
        for ((field, daysByLevel) in review.symptomBreakdown) {
            assertEquals(field.levels().associateWith { 0 }, daysByLevel)
        }
    }
}
