package com.pillbox.core.data.store

import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.store.BleedingPeriodStore
import com.pillbox.core.model.store.SymptomDayStore
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun writeBeforeLoadIsRejected() = runTest {
        val periods = FakePeriodStore(listOf(period))
        // 库里 12-07 已有「无痛经」。
        val symptoms = FakeSymptomStore(listOf(symptom))
        val store = RoomPeriodStore(periods, symptoms, {}, backgroundScope)

        // 首次加载完成前不接收写入：此时快照是空的，接受会让差集删除对着空基线算。
        val accepted = store.save(
            PeriodRecords(symptoms = listOf(SymptomDay(date = symptom.date, mood = MoodLevel.CALM))),
        )
        store.awaitPendingWrites()

        assertFalse(accepted)
        // 库里的记录原样保留，没有被这次写入的部分快照覆盖或删除。
        assertEquals(symptom, symptoms.symptomOn(symptom.date))
        assertEquals(listOf(period), periods.periods)
        // 加载完成后快照就是库里的记录。
        assertEquals(listOf(period), store.records.value.periods)
        assertEquals(listOf(symptom), store.records.value.symptoms)
    }

    @Test
    fun writeFailureIsReportedAndNextWriteIsRejected() = runTest {
        val errors = mutableListOf<Throwable>()
        val symptoms = FakeSymptomStore()
        val failingSymptoms = object : SymptomDayStore by symptoms {
            override suspend fun upsertSymptom(day: SymptomDay): Unit =
                throw IllegalStateException("disk full")
        }
        val store = RoomPeriodStore(
            periods = FakePeriodStore(),
            symptoms = failingSymptoms,
            clearAll = {},
            scope = backgroundScope,
            onWriteError = { errors += it },
        )
        store.awaitLoaded()

        assertTrue(store.save(PeriodRecords(symptoms = listOf(symptom))))
        store.awaitPendingWrites()

        // 落库失败被上报，进程不崩。
        assertEquals(1, errors.size)
        // 失败后的下一次写入被拒绝，调用方据此提示「保存失败，请重试」；再下一次放行。
        assertFalse(store.save(PeriodRecords(symptoms = listOf(symptom))))
        assertTrue(store.save(PeriodRecords(symptoms = listOf(symptom))))
        store.awaitPendingWrites()
    }

    @Test
    fun clearBeforeLoadDoesNotResurrectRows() = runTest {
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

        // 加载未完成就清除：已载数据不能被回填，否则界面上会重新出现刚删掉的记录。
        store.clear()
        store.awaitPendingWrites()

        assertEquals(1, cleared)
        assertEquals(PeriodRecords(), store.records.value)
        assertTrue(periods.periods.isEmpty())
        assertTrue(symptoms.symptoms.isEmpty())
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

        // 先排一次写入，再清除：队列里的旧提交必须被 generation 令牌丢弃。
        store.save(
            PeriodRecords(symptoms = listOf(symptom.copy(pain = PainLevel.SEVERE))),
        )
        store.clear()
        store.awaitPendingWrites()

        assertEquals(1, cleared)
        assertEquals(PeriodRecords(), store.records.value)
        assertTrue(periods.periods.isEmpty())
        assertTrue(symptoms.symptoms.isEmpty())
        // 队列里的旧提交被 generation 令牌丢弃：没有跑差集删除，数据只由 clearAll 处理。
        assertEquals(0, periods.deletes)
        assertEquals(0, symptoms.deletes)
    }

    private class FakePeriodStore(
        initial: List<BleedingPeriod> = emptyList(),
    ) : BleedingPeriodStore {
        val periods: MutableList<BleedingPeriod> = initial.toMutableList()

        /** 落库时的删除次数：用来确认清除后排队的旧提交没有继续做差集删除。 */
        var deletes: Int = 0
            private set

        override suspend fun periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod> =
            periods.filter { it.startDate <= to && (it.endDate ?: LocalDate.MAX) >= from }

        override suspend fun upsertPeriod(period: BleedingPeriod) {
            periods.removeAll { it.id == period.id }
            periods += period
        }

        override suspend fun deletePeriod(id: String) {
            deletes++
            periods.removeAll { it.id == id }
        }
    }

    private class FakeSymptomStore(
        initial: List<SymptomDay> = emptyList(),
    ) : SymptomDayStore {
        val symptoms: MutableList<SymptomDay> = initial.toMutableList()

        /** 落库时的删除次数：用来确认清除后排队的旧提交没有继续做差集删除。 */
        var deletes: Int = 0
            private set

        override suspend fun symptomOn(date: LocalDate): SymptomDay? =
            symptoms.firstOrNull { it.date == date }

        override suspend fun symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay> =
            symptoms.filter { it.date in from..to }

        override suspend fun upsertSymptom(day: SymptomDay) {
            symptoms.removeAll { it.date == day.date }
            symptoms += day
        }

        override suspend fun deleteSymptom(date: LocalDate) {
            deletes++
            symptoms.removeAll { it.date == date }
        }
    }
}
