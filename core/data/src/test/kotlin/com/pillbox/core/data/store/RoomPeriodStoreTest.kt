package com.pillbox.core.data.store

import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.store.BleedingPeriodStore
import com.pillbox.core.model.store.SymptomDayStore
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 经期快照的落库语义。
 *
 * 症状以日期为自然键：整行覆盖，快记被清除时删除该行；
 * 出血区间按 id upsert，删除后不再留在库里。
 */
class RoomPeriodStoreTest {

    private val period = BleedingPeriod(
        id = "bl_02",
        startDate = LocalDate.of(2026, 12, 6),
        endDate = null,
    )

    private val symptom = SymptomDay(
        date = LocalDate.of(2026, 12, 7),
        pain = com.pillbox.core.model.period.PainLevel.NONE,
    )

    @Test
    fun loadsPeriodsAndSymptomsFromStorage() = runTest {
        val periods = FakePeriodStore(listOf(period))
        val symptoms = FakeSymptomStore(listOf(symptom))
        val store = RoomPeriodStore(periods, symptoms, {}, backgroundScope)

        store.awaitLoaded()

        assertEquals(listOf(period), store.records.value.periods)
        assertEquals(listOf(symptom), store.records.value.symptoms)
    }

    @Test
    fun savePersistsSymptomsAndPeriods() = runTest {
        val periods = FakePeriodStore()
        val symptoms = FakeSymptomStore()
        val store = RoomPeriodStore(periods, symptoms, {}, backgroundScope)
        store.awaitLoaded()

        store.save(PeriodRecords(periods = listOf(period), symptoms = listOf(symptom)))
        store.awaitPendingWrites()

        assertEquals(listOf(period), periods.periods)
        assertEquals(listOf(symptom), symptoms.symptoms)
    }

    @Test
    fun removedSymptomIsDeletedFromStorage() = runTest {
        val periods = FakePeriodStore()
        val symptoms = FakeSymptomStore(listOf(symptom))
        val store = RoomPeriodStore(periods, symptoms, {}, backgroundScope)
        store.awaitLoaded()

        // 四项都清除后该日不再有记录，对应的行也要删掉。
        store.save(PeriodRecords())
        store.awaitPendingWrites()

        assertTrue(symptoms.symptoms.isEmpty())
    }

    @Test
    fun removedPeriodIsDeletedFromStorage() = runTest {
        val periods = FakePeriodStore(listOf(period))
        val symptoms = FakeSymptomStore()
        val store = RoomPeriodStore(periods, symptoms, {}, backgroundScope)
        store.awaitLoaded()

        store.save(PeriodRecords())
        store.awaitPendingWrites()

        assertTrue(periods.periods.isEmpty())
    }

    @Test
    fun sameDateSymptomOverwritesTheSameRow() = runTest {
        val periods = FakePeriodStore()
        val symptoms = FakeSymptomStore()
        val store = RoomPeriodStore(periods, symptoms, {}, backgroundScope)
        store.awaitLoaded()

        store.save(PeriodRecords(symptoms = listOf(symptom)))
        store.awaitPendingWrites()
        store.save(
            PeriodRecords(
                symptoms = listOf(
                    symptom.copy(pain = com.pillbox.core.model.period.PainLevel.MODERATE),
                ),
            ),
        )
        store.awaitPendingWrites()

        assertEquals(1, symptoms.symptoms.size)
        assertEquals(
            com.pillbox.core.model.period.PainLevel.MODERATE,
            symptoms.symptoms.single().pain,
        )
    }

    @Test
    fun clearDropsQueuedWritesAndResetsSnapshot() = runTest {
        val periods = FakePeriodStore(listOf(period))
        val symptoms = FakeSymptomStore(listOf(symptom))
        var cleared = 0
        val store = RoomPeriodStore(
            periods = periods,
            symptoms = symptoms,
            clearAll = {
                cleared++
                periods.periods.clear()
                symptoms.symptoms.clear()
            },
            scope = backgroundScope,
        )
        store.awaitLoaded()

        store.clear()
        store.awaitPendingWrites()

        assertEquals(1, cleared)
        assertEquals(PeriodRecords(), store.records.value)
        assertTrue(periods.periods.isEmpty())
        assertTrue(symptoms.symptoms.isEmpty())
    }

    private class FakePeriodStore(
        initial: List<BleedingPeriod> = emptyList(),
    ) : BleedingPeriodStore {
        val periods: MutableList<BleedingPeriod> = initial.toMutableList()

        override suspend fun periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod> =
            periods.filter { it.startDate <= to && (it.endDate ?: LocalDate.MAX) >= from }

        override suspend fun upsertPeriod(period: BleedingPeriod) {
            periods.removeAll { it.id == period.id }
            periods += period
        }

        override suspend fun deletePeriod(id: String) {
            periods.removeAll { it.id == id }
        }
    }

    private class FakeSymptomStore(
        initial: List<SymptomDay> = emptyList(),
    ) : SymptomDayStore {
        val symptoms: MutableList<SymptomDay> = initial.toMutableList()

        override suspend fun symptomOn(date: LocalDate): SymptomDay? =
            symptoms.firstOrNull { it.date == date }

        override suspend fun symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay> =
            symptoms.filter { it.date in from..to }

        override suspend fun upsertSymptom(day: SymptomDay) {
            symptoms.removeAll { it.date == day.date }
            symptoms += day
        }

        override suspend fun deleteSymptom(date: LocalDate) {
            symptoms.removeAll { it.date == date }
        }
    }
}
