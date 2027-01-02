package com.pillbox.core.data.store

import com.pillbox.core.data.db.PrivateNoteEntity
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.CommonSymptomPreferences
import com.pillbox.core.model.period.EstimateCondition
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.period.PrivateNote
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.period.reviewMonth
import com.pillbox.core.model.store.BleedingAmountStore
import com.pillbox.core.model.store.BleedingPeriodStore
import com.pillbox.core.model.store.CommonSymptomStore
import com.pillbox.core.model.store.PrivateNoteStore
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.model.store.SymptomDayStore
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 经期快照的落库语义。
 *
 * 症状以日期为自然键：整行覆盖，快记被清除时删除该行；
 * 出血区间按 id upsert，删除后不再留在库里。
 */
class RoomPeriodStoreTest {

    private val clock = FixedClock(Instant.parse("2026-12-07T01:30:00Z"), ZoneId.of("Asia/Shanghai"))

    private val period = BleedingPeriod(
        id = "bl_02",
        startDate = LocalDate.of(2026, 12, 6),
        endDate = null,
    )

    private val symptom = SymptomDay(
        date = LocalDate.of(2026, 12, 7),
        pain = PainLevel.NONE,
    )

    @Test
    fun loadsPeriodsAndSymptomsFromStorage() = runTest {
        val periods = FakePeriodStore(listOf(period))
        val symptoms = FakeSymptomStore(listOf(symptom))
        val store = RoomPeriodStore(periods, symptoms, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope)

        store.awaitLoaded()

        assertEquals(listOf(period), store.records.value.periods)
        assertEquals(listOf(symptom), store.records.value.symptoms)
    }

    @Test
    fun savePersistsSymptomsAndPeriods() = runTest {
        val periods = FakePeriodStore()
        val symptoms = FakeSymptomStore()
        val store = RoomPeriodStore(periods, symptoms, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope)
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
        val store = RoomPeriodStore(periods, symptoms, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope)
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
        val store = RoomPeriodStore(periods, symptoms, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope)
        store.awaitLoaded()

        store.save(PeriodRecords())
        store.awaitPendingWrites()

        assertTrue(periods.periods.isEmpty())
    }

    @Test
    fun sameDateSymptomOverwritesTheSameRow() = runTest {
        val periods = FakePeriodStore()
        val symptoms = FakeSymptomStore()
        val store = RoomPeriodStore(periods, symptoms, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope)
        store.awaitLoaded()

        store.save(PeriodRecords(symptoms = listOf(symptom)))
        store.awaitPendingWrites()
        store.save(
            PeriodRecords(
                symptoms = listOf(
                    symptom.copy(pain = PainLevel.MODERATE),
                ),
            ),
        )
        store.awaitPendingWrites()

        assertEquals(1, symptoms.symptoms.size)
        assertEquals(
            PainLevel.MODERATE,
            symptoms.symptoms.single().pain,
        )
    }

    @Test
    fun writeBeforeLoadIsRejected() = runTest {
        val periods = FakePeriodStore(listOf(period))
        // 库里 12-07 已有「无痛经」。
        val symptoms = FakeSymptomStore(listOf(symptom))
        val store = RoomPeriodStore(periods, symptoms, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope)

        // 首次加载完成前不接收写入，避免用占位快照覆盖历史。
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
    fun failedSecondReadBlocksEveryEditUntilBothTablesAreAvailable() = runTest {
        val crossMonth = BleedingPeriod("bl_01", LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 2))
        val periods = FakePeriodStore(listOf(crossMonth, period))
        val symptoms = FakeSymptomStore(listOf(symptom))
        var reads = 0
        val failingRead = object : SymptomDayStore by symptoms {
            override suspend fun symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay> {
                if (++reads == 1) error("read failed: ${symptom.date}")
                return symptoms.symptomsIn(from, to)
            }
        }
        val errors = mutableListOf<Throwable>()
        val store = RoomPeriodStore(periods, failingRead, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope, { errors += it })
        val service = PeriodService(clock, store)
        val rejected = WriteResult.Error(WriteResult.Reason.WRITE_FAILED)
        assertEquals(rejected, service.endBleeding(clock.today()))
        store.awaitLoaded()

        assertEquals(StorageState.LOAD_FAILED, service.storageState.value)
        assertFalse(store.isLoaded)
        assertEquals(PeriodRecords(), store.records.value)
        assertEquals(EstimateCondition.DATA_UNAVAILABLE, service.estimate().condition)
        assertFalse(store.save(PeriodRecords()))
        assertEquals(rejected, service.startBleeding(period.startDate))
        assertEquals(rejected, service.endBleeding(clock.today()))
        assertEquals(rejected, service.upsertPeriod(period))
        assertEquals(rejected, service.deletePeriod(period.id))
        assertEquals(rejected, service.setSymptom(symptom.date, SymptomField.PAIN, null))
        assertFalse(errors.single().toString().contains(symptom.date.toString()))
        assertNull(errors.single().cause)

        service.retryStorage()
        service.retryStorage()
        assertEquals(StorageState.LOADING, service.storageState.value)
        store.awaitLoaded()
        assertEquals(2, reads)
        assertEquals(StorageState.SAVED, service.storageState.value)
        assertEquals(PeriodTodaySummary.Bleeding(period.startDate, 2), service.todaySummary())
        assertEquals(symptom, service.symptoms(symptom.date))
        val review = service.observeRecords().value.reviewMonth(YearMonth.of(2026, 12), clock.today())
        assertEquals(setOf(1, 2, 6, 7), review.bleedingByDate.keys.map { it.dayOfMonth }.toSet())
        assertEquals(listOf(symptom), review.symptomDays)
    }

    @Test
    fun unavailableAmountHistoryRejectsPartialSnapshotUntilRetry() = runTest {
        val periods = FakePeriodStore(listOf(period))
        val symptoms = FakeSymptomStore(listOf(symptom))
        val amounts = FakeAmountStore(mapOf(symptom.date to BleedingAmount.MODERATE))
        var failed = false
        val unavailable = object : BleedingAmountStore by amounts {
            override suspend fun amountsIn(from: LocalDate, to: LocalDate): Map<LocalDate, BleedingAmount> {
                if (!failed) {
                    failed = true
                    error("amount unavailable")
                }
                return amounts.amountsIn(from, to)
            }
        }
        val store = RoomPeriodStore(periods, symptoms, unavailable, FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope)
        store.awaitLoaded()
        assertEquals(StorageState.LOAD_FAILED, store.storageState.value)
        assertEquals(PeriodRecords(), store.records.value)
        assertFalse(store.save(PeriodRecords()))
        store.retry()
        store.awaitLoaded()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(
            PeriodRecords(listOf(period), listOf(symptom), mapOf(symptom.date to BleedingAmount.MODERATE)),
            store.records.value,
        )
    }

    @Test
    fun amountEditRetryUsesLatestDatesWithoutChangingPeriodsOrSymptoms() = runTest {
        val periods = FakePeriodStore(listOf(period))
        val symptoms = FakeSymptomStore(listOf(symptom))
        val amounts = FakeAmountStore(
            mapOf(period.startDate to BleedingAmount.LIGHT, symptom.date to BleedingAmount.HEAVY),
        )
        var fail = true
        val store = RoomPeriodStore(periods, symptoms, amounts, FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope, transaction = { write ->
            if (fail) error("disk full")
            write()
        })
        store.awaitLoaded()
        val latest = store.records.value.copy(amounts = mapOf(symptom.date to BleedingAmount.SPOTTING))
        assertTrue(store.save(latest))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(2, amounts.values.size)
        fail = false
        store.retry()
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(latest.amounts, amounts.values)
        assertEquals(listOf(period), periods.periods)
        assertEquals(listOf(symptom), symptoms.symptoms)
    }

    @Test
    fun noteDiagnosticsRedactContentsAndFailedLoadCannotEraseHistory() = runTest {
        val date = symptom.date
        val note = PrivateNote("合成备注-防泄露")
        val entity = PrivateNoteEntity(date, note.text)
        assertFalse(entity.toString().contains(note.text))
        assertFalse(entity.toString().contains(date.toString()))
        val disk = FakeNoteStore(mapOf(date to note))
        var failRead = true
        var failWrite = true
        val notes = object : PrivateNoteStore by disk {
            override suspend fun notesIn(from: LocalDate, to: LocalDate): Map<LocalDate, PrivateNote> {
                if (failRead) error("read $date ${note.text}")
                return disk.notesIn(from, to)
            }

            override suspend fun upsertNote(date: LocalDate, note: PrivateNote) {
                if (failWrite) error("write $date ${note.text}")
                disk.upsertNote(date, note)
            }
        }
        val errors = mutableListOf<Throwable>()
        val store = RoomPeriodStore(
            FakePeriodStore(listOf(period)), FakeSymptomStore(listOf(symptom)), FakeAmountStore(), notes,
            commonSymptoms = FakeCommonStore(),
            endChecks = FakeEndCheckStore(),
            clearAll = {}, scope = backgroundScope, onWriteError = { errors += it },
        )
        store.awaitLoaded()
        assertEquals(StorageState.LOAD_FAILED, store.storageState.value)
        assertFalse(store.save(PeriodRecords()))
        failRead = false
        store.retry()
        store.awaitLoaded()
        assertEquals(note, store.records.value.notes[date])
        assertFalse(store.records.value.toString().contains(note.text))

        val edited = PrivateNote("合成备注-更正")
        assertTrue(store.save(store.records.value.copy(notes = mapOf(date to edited))))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(note, disk.values[date])
        assertEquals(2, errors.size)
        for (error in errors) {
            assertFalse(error.toString().contains(date.toString()))
            assertFalse(error.toString().contains(note.text))
            assertFalse(error.toString().contains(edited.text))
            assertNull(error.cause)
        }
        failWrite = false
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(edited, disk.values[date])
    }

    @Test
    fun hiddenCommonSymptomsRetainHistoryAndRetryDoesNotRewriteUnchangedDays() = runTest {
        val date = symptom.date
        val previous = date.minusDays(1)
        val disk = FakeCommonStore()
        disk.days[previous] = setOf(CommonSymptom.NAUSEA)
        var failRead = true
        var failWrite = true
        val common = object : CommonSymptomStore by disk {
            override suspend fun commonPreferences(): CommonSymptomPreferences {
                if (failRead) error("preferences unavailable")
                return disk.commonPreferences()
            }

            override suspend fun setCommonPreferences(preferences: CommonSymptomPreferences) {
                if (failWrite) error("write interrupted")
                disk.setCommonPreferences(preferences)
            }
        }
        val store = RoomPeriodStore(
            FakePeriodStore(), FakeSymptomStore(), FakeAmountStore(), FakeNoteStore(), common, FakeEndCheckStore(),
            clearAll = {}, scope = backgroundScope,
        )
        store.awaitLoaded()
        assertEquals(StorageState.LOAD_FAILED, store.storageState.value)
        assertFalse(store.save(PeriodRecords()))
        failRead = false
        store.retry()
        store.awaitLoaded()
        assertEquals(mapOf(previous to setOf(CommonSymptom.NAUSEA)), store.records.value.commonSymptoms)

        val hidden = CommonSymptomPreferences(order = CommonSymptom.entries.reversed(), visible = emptySet())
        val selected = setOf(CommonSymptom.HEADACHE, CommonSymptom.BACKACHE)
        val latest = store.records.value.copy(
            commonSymptoms = disk.days + (date to selected),
            commonPreferences = hidden,
        )
        assertTrue(store.save(latest))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        failWrite = false
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(1, disk.dayWrites)
        assertEquals(latest.commonSymptoms, disk.days)
        assertEquals(hidden, disk.preferences)
        assertTrue(store.save(latest.copy(commonPreferences = CommonSymptomPreferences())))
        store.awaitPendingWrites()
        assertEquals(1, disk.dayWrites)
        assertEquals(latest.commonSymptoms, disk.days)
        assertEquals(CommonSymptomPreferences(), disk.preferences)
    }

    @Test
    fun everyServiceEditCanBeRetriedWithoutRepeatingTheCommand() = runTest {
        val periods = FakePeriodStore()
        val symptoms = FakeSymptomStore()
        var attempts = 0
        val store = RoomPeriodStore(periods, symptoms, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope, transaction = { write ->
            if (++attempts % 2 == 1) error("disk full")
            write()
        })
        val service = PeriodService(clock, store)
        store.awaitLoaded()

        suspend fun retryEdit(result: WriteResult<*>) {
            assertTrue(result is WriteResult.Ok)
            assertEquals(StorageState.PENDING, service.storageState.value)
            store.awaitPendingWrites()
            assertEquals(StorageState.SAVE_FAILED, service.storageState.value)
            val expected = store.records.value
            service.retryStorage()
            service.retryStorage()
            store.awaitPendingWrites()
            assertEquals(StorageState.SAVED, service.storageState.value)
            assertEquals(expected, PeriodRecords(periods.periods, symptoms.symptoms))
        }

        retryEdit(service.startBleeding(period.startDate))
        val started = periods.periods.single()
        retryEdit(service.endBleeding(clock.today()))
        assertEquals(clock.today(), periods.periods.single().endDate)
        retryEdit(service.upsertPeriod(started.copy(endDate = started.startDate)))
        retryEdit(service.deletePeriod(started.id))
        assertTrue(periods.periods.isEmpty())
        retryEdit(service.setSymptom(symptom.date, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE)))
        assertEquals(symptom, symptoms.symptoms.single())
        retryEdit(service.setSymptom(symptom.date, SymptomField.MOOD, SymptomLevel.Mood(MoodLevel.CALM)))
        assertEquals(symptom.copy(mood = MoodLevel.CALM), symptoms.symptoms.single())
        retryEdit(service.setSymptom(symptom.date, SymptomField.PAIN, null))
        assertNull(symptoms.symptoms.single().pain)
        retryEdit(service.setSymptom(symptom.date, SymptomField.MOOD, null))
        assertTrue(symptoms.symptoms.isEmpty())
        val review = store.records.value.reviewMonth(YearMonth.from(symptom.date), clock.today())
        assertTrue(review.symptomDays.isEmpty())
        assertEquals(16, attempts)
    }

    @Test
    fun partialSaveCanBeSupersededByDeletionWithoutRetryingFailedSnapshot() = runTest {
        val errors = mutableListOf<Throwable>()
        val periods = FakePeriodStore()
        val symptoms = FakeSymptomStore()
        val failingSymptoms = object : SymptomDayStore by symptoms {
            override suspend fun upsertSymptom(day: SymptomDay): Unit =
                throw IllegalStateException("disk full: $day")
        }
        val store = RoomPeriodStore(
            periods = periods,
            symptoms = failingSymptoms,
            amounts = FakeAmountStore(),
            notes = FakeNoteStore(),
            commonSymptoms = FakeCommonStore(),
            endChecks = FakeEndCheckStore(),
            clearAll = {},
            scope = backgroundScope,
            onWriteError = { errors += it },
        )
        store.awaitLoaded()

        assertTrue(store.save(PeriodRecords(listOf(period), listOf(symptom))))
        store.awaitPendingWrites()

        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertFalse(errors.single().toString().contains(symptom.date.toString()))
        assertNull(errors.single().cause)
        assertEquals(listOf(period), periods.periods)
        assertTrue(symptoms.symptoms.isEmpty())
        assertTrue(store.save(PeriodRecords()))
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertTrue(periods.periods.isEmpty())
        assertTrue(symptoms.symptoms.isEmpty())
    }

    @Test
    fun lateFailureAfterWritingBothTablesCannotReplaceANewerEdit() = runTest {
        val periods = FakePeriodStore()
        val symptoms = FakeSymptomStore()
        val written = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val errors = mutableListOf<Throwable>()
        val store = RoomPeriodStore(periods, symptoms, FakeAmountStore(), FakeNoteStore(), FakeCommonStore(), FakeEndCheckStore(), {}, backgroundScope, { errors += it }) { write ->
            write()
            if (written.complete(Unit)) {
                release.await()
                error("lost acknowledgement")
            }
        }
        store.awaitLoaded()
        assertTrue(store.save(PeriodRecords(listOf(period), listOf(symptom))))
        written.await()
        val edited = period.copy(endDate = clock.today())
        val latest = PeriodRecords(periods = listOf(edited))
        assertTrue(store.save(latest))
        release.complete(Unit)
        store.awaitPendingWrites()

        assertTrue(errors.isEmpty())
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(latest, store.records.value)
        assertEquals(listOf(edited), periods.periods)
        assertTrue(symptoms.symptoms.isEmpty())
    }

    @Test
    fun clearRetryNeverReplaysTheFailedSave() = runTest {
        val periods = FakePeriodStore(listOf(period))
        val symptoms = FakeSymptomStore()
        var writes = 0
        var clears = 0
        val store = RoomPeriodStore(
            periods = periods,
            symptoms = symptoms,
            amounts = FakeAmountStore(),
            notes = FakeNoteStore(),
            commonSymptoms = FakeCommonStore(),
            endChecks = FakeEndCheckStore(),
            clearAll = {
                if (++clears == 1) error("clear failed")
                periods.periods.clear()
                symptoms.symptoms.clear()
            },
            scope = backgroundScope,
            transaction = {
                writes++
                error("save failed")
            },
        )
        store.awaitLoaded()
        store.save(PeriodRecords(listOf(period), listOf(symptom)))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        store.clear()
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.CLEAR_FAILED, store.storageState.value)
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(1, writes)
        assertEquals(2, clears)
        assertEquals(PeriodRecords(), store.records.value)
        assertTrue(periods.periods.isEmpty())
        assertTrue(symptoms.symptoms.isEmpty())
    }

    @Test
    fun clearBeforeLoadDoesNotResurrectRows() = runTest {
        val periods = FakePeriodStore(listOf(period))
        val symptoms = FakeSymptomStore(listOf(symptom))
        var cleared = 0
        val store = RoomPeriodStore(
            periods = periods,
            symptoms = symptoms,
            amounts = FakeAmountStore(),
            notes = FakeNoteStore(),
            commonSymptoms = FakeCommonStore(),
            endChecks = FakeEndCheckStore(),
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
            amounts = FakeAmountStore(),
            notes = FakeNoteStore(),
            commonSymptoms = FakeCommonStore(),
            endChecks = FakeEndCheckStore(),
            clearAll = {
                cleared++
                periods.periods.clear()
                symptoms.symptoms.clear()
            },
            scope = backgroundScope,
        )
        store.awaitLoaded()

        // 先排一次写入，再清除，队列里的旧提交必须失效。
        store.save(
            PeriodRecords(symptoms = listOf(symptom.copy(pain = PainLevel.SEVERE))),
        )
        store.clear()
        store.awaitPendingWrites()

        assertEquals(1, cleared)
        assertEquals(PeriodRecords(), store.records.value)
        assertTrue(periods.periods.isEmpty())
        assertTrue(symptoms.symptoms.isEmpty())
        // 没有跑差集删除，数据只由 clearAll 处理。
        assertEquals(0, periods.deletes)
        assertEquals(0, symptoms.deletes)
    }

    @Test
    fun failedDeferralReadBlocksOverwriteAndRetryRestoresOriginalDate() = runTest {
        val disk = FakeEndCheckStore()
        val nextDate = LocalDate.of(2027, 1, 1)
        disk.setThreshold(10)
        disk.putDeferral(period.id, nextDate)
        var fail = true
        val unreliable = object : EndCheckStore by disk {
            override suspend fun deferrals(): Map<String, LocalDate> {
                if (fail) error("模拟延期读取中断")
                return disk.deferrals()
            }
        }
        val store = RoomPeriodStore(
            FakePeriodStore(listOf(period)), FakeSymptomStore(), FakeAmountStore(), FakeNoteStore(),
            FakeCommonStore(), unreliable, clearAll = {}, scope = backgroundScope,
        )
        store.awaitLoaded()
        assertEquals(StorageState.LOAD_FAILED, store.storageState.value)
        assertFalse(store.save(PeriodRecords()))
        fail = false
        store.retry()
        store.awaitLoaded()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(10, store.records.value.endCheckThreshold)
        assertEquals(mapOf(period.id to nextDate), store.records.value.endCheckDeferrals)

        val disabled = store.records.value.copy(endCheckThreshold = 0, endCheckDeferrals = emptyMap())
        assertTrue(store.save(disabled))
        store.awaitPendingWrites()
        assertEquals(0, disk.threshold())
        assertTrue(disk.deferrals().isEmpty())
    }

    private class FakeEndCheckStore : EndCheckStore {
        private var days = 8
        private val entries = mutableMapOf<String, LocalDate>()

        override suspend fun threshold() = days
        override suspend fun setThreshold(days: Int) {
            this.days = days
        }

        override suspend fun deferrals() = entries.toMap()
        override suspend fun putDeferral(periodId: String, nextDate: LocalDate) {
            entries[periodId] = nextDate
        }

        override suspend fun deleteDeferral(periodId: String) {
            entries.remove(periodId)
        }
    }

    private class FakeCommonStore : CommonSymptomStore {
        val days = mutableMapOf<LocalDate, Set<CommonSymptom>>()
        var preferences = CommonSymptomPreferences()
        var dayWrites = 0

        override suspend fun commonSymptoms() = days.toMap()

        override suspend fun setCommonSymptoms(date: LocalDate, symptoms: Set<CommonSymptom>) {
            dayWrites++
            if (symptoms.isEmpty()) days.remove(date) else days[date] = symptoms
        }

        override suspend fun commonPreferences() = preferences

        override suspend fun setCommonPreferences(preferences: CommonSymptomPreferences) {
            this.preferences = preferences
        }
    }

    private class FakeNoteStore(
        initial: Map<LocalDate, PrivateNote> = emptyMap(),
    ) : PrivateNoteStore {
        val values = initial.toMutableMap()

        override suspend fun notesIn(from: LocalDate, to: LocalDate): Map<LocalDate, PrivateNote> =
            values.filterKeys { it in from..to }

        override suspend fun upsertNote(date: LocalDate, note: PrivateNote) {
            values[date] = note
        }

        override suspend fun deleteNote(date: LocalDate) {
            values.remove(date)
        }
    }

    private class FakeAmountStore(
        initial: Map<LocalDate, BleedingAmount> = emptyMap(),
    ) : BleedingAmountStore {
        val values = initial.toMutableMap()

        override suspend fun amountsIn(from: LocalDate, to: LocalDate): Map<LocalDate, BleedingAmount> =
            values.filterKeys { it in from..to }

        override suspend fun upsertAmount(date: LocalDate, amount: BleedingAmount) {
            values[date] = amount
        }

        override suspend fun deleteAmount(date: LocalDate) {
            values.remove(date)
        }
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
