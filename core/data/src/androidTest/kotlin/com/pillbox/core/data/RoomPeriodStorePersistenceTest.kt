package com.pillbox.core.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.store.RoomBleedingPeriodStore
import com.pillbox.core.data.store.RoomFocusSessionStore
import com.pillbox.core.data.store.RoomPeriodStore
import com.pillbox.core.data.store.RoomPillBoardStore
import com.pillbox.core.data.store.RoomSymptomDayStore
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.SleepLevel
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.period.reviewMonth
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.model.store.SymptomDayStore
import com.pillbox.core.testing.SampleData
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真实磁盘数据库：快记在关闭并重新打开后可读，清除与回写都落库。
 */
@RunWith(AndroidJUnit4::class)
class RoomPeriodStorePersistenceTest {

    private lateinit var context: Context
    private var database: PillboxDatabase? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(DB_NAME)
    }

    @After
    fun tearDown() {
        database?.close()
        database = null
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun symptomsSurviveCloseAndReopen() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val symptom = SymptomDay(
            date = LocalDate.of(2026, 12, 7),
            pain = PainLevel.NONE,
            mood = MoodLevel.IRRITABLE,
            energy = EnergyLevel.LOW,
            sleep = SleepLevel.BAD,
        )

        store.save(PeriodRecords(symptoms = listOf(symptom)))
        store.awaitPendingWrites()
        first.close()
        database = null

        val reopened = store(open())
        reopened.awaitLoaded()

        val restored = reopened.records.value.symptoms.single()
        assertEquals(PainLevel.NONE, restored.pain)
        assertEquals(MoodLevel.IRRITABLE, restored.mood)
        assertEquals(EnergyLevel.LOW, restored.energy)
        assertEquals(SleepLevel.BAD, restored.sleep)
    }

    @Test
    fun clearedSymptomIsRemovedFromDisk() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val symptom = SymptomDay(
            date = LocalDate.of(2026, 12, 7),
            pain = PainLevel.NONE,
        )

        store.save(PeriodRecords(symptoms = listOf(symptom)))
        store.awaitPendingWrites()
        // 四项都清空后该日不再有记录。
        store.save(PeriodRecords())
        store.awaitPendingWrites()
        first.close()
        database = null

        val second = open()
        val reopened = store(second)
        reopened.awaitLoaded()

        assertTrue(reopened.records.value.symptoms.isEmpty())
        assertNull(RoomSymptomDayStore(second).symptomOn(LocalDate.of(2026, 12, 7)))
    }

    @Test
    fun bleedingPeriodsSurviveCloseAndReopen() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val period = BleedingPeriod(
            id = "bl_02",
            startDate = LocalDate.of(2026, 12, 6),
            endDate = null,
        )

        store.save(PeriodRecords(periods = listOf(period)))
        store.awaitPendingWrites()
        first.close()
        database = null

        val reopened = store(open())
        reopened.awaitLoaded()

        val restored = reopened.records.value.periods.single()
        assertEquals("bl_02", restored.id)
        assertTrue(restored.isOngoing)
    }

    @Test
    fun symptomFailureRollsBackBothTablesAndRetryRestoresMonthReviews() = runBlocking {
        val first = open()
        val disk = RoomSymptomDayStore(first)
        var fail = true
        val store = store(first, symptoms = object : SymptomDayStore by disk {
            override suspend fun upsertSymptom(day: SymptomDay) {
                if (fail) error("write failed")
                disk.upsertSymptom(day)
            }
        })
        store.awaitLoaded()
        val today = LocalDate.of(2027, 1, 3)
        val records = PeriodRecords(
            periods = listOf(
                BleedingPeriod("bl_01", LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 2)),
                BleedingPeriod("bl_03", LocalDate.of(2026, 12, 29), today),
                BleedingPeriod("overlap", LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 1)),
            ),
            symptoms = listOf(
                SymptomDay(LocalDate.of(2026, 11, 30), pain = PainLevel.MODERATE),
                SampleData.baseSymptom(),
                SymptomDay(
                    date = LocalDate.of(2026, 12, 8),
                    pain = PainLevel.MILD,
                    mood = MoodLevel.CALM,
                    energy = EnergyLevel.LOW,
                    sleep = SleepLevel.NORMAL,
                ),
            ),
        )
        assertTrue(store.save(records))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        val diskPeriods = RoomBleedingPeriodStore(first)
        assertTrue(diskPeriods.periodsOverlapping(records.periods.first().startDate, today).isEmpty())
        assertNull(disk.symptomOn(SampleData.BASE_DATE))

        fail = false
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        first.close()

        val reopened = store(open())
        reopened.awaitLoaded()
        val restored = reopened.records.value
        assertEquals(records, restored)
        val december = restored.reviewMonth(YearMonth.of(2026, 12), today)
        assertEquals(setOf(1, 2, 29, 30, 31), december.bleedingByDate.keys.map { it.dayOfMonth }.toSet())
        assertEquals(3, restored.reviewMonth(YearMonth.of(2027, 1), today).bleedingByDate.size)
        assertEquals(PainLevel.NONE, december.symptomDays.first().pain)
        assertNull(december.symptomDays.first().mood)
        assertEquals(listOf(2, 1, 1, 1), december.symptomBreakdown.map { it.filledDays })
        assertEquals(
            listOf(records.symptoms.last()),
            december.matchingSymptomDays(SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MILD)),
        )
        assertEquals(
            listOf(SampleData.baseSymptom()),
            december.matchingSymptomDays(SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE)),
        )
    }

    @Test
    fun lostAcknowledgementThenRetriedDeletionDoesNotResurrectRowsOrTouchOtherModules() = runBlocking {
        val first = open()
        RoomPillBoardStore(first).upsertBoard(SampleData.boardA())
        RoomFocusSessionStore(first).upsertSession(SampleData.baseFocusSession())
        var attempts = 0
        val store = store(first, transaction = { write ->
            when (++attempts) {
                1 -> {
                    first.withTransaction { write() }
                    error("lost acknowledgement")
                }
                2 -> error("delete failed")
                else -> first.withTransaction { write() }
            }
        })
        store.awaitLoaded()
        val snapshot = PeriodRecords(listOf(SampleData.ongoingBleeding()), listOf(SampleData.baseSymptom()))
        assertTrue(store.save(snapshot))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(SampleData.baseSymptom(), RoomSymptomDayStore(first).symptomOn(SampleData.BASE_DATE))
        assertTrue(store.save(PeriodRecords()))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        first.close()

        val second = open()
        val reopened = store(second)
        reopened.awaitLoaded()
        assertEquals(StorageState.SAVED, reopened.storageState.value)
        assertEquals(PeriodRecords(), reopened.records.value)
        assertEquals(listOf(SampleData.boardA()), RoomPillBoardStore(second).boards())
        assertEquals(listOf(SampleData.baseFocusSession()), RoomFocusSessionStore(second).allSessions())
    }

    @Test
    fun clearingDuringAnInFlightWriteDiscardsItsLateFailureAndRetry() = runBlocking {
        val first = open()
        val committed = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val store = store(first, transaction = { write ->
            first.withTransaction { write() }
            committed.complete(Unit)
            release.await()
            error("lost acknowledgement")
        })
        store.awaitLoaded()
        val snapshot = PeriodRecords(listOf(SampleData.ongoingBleeding()), listOf(SampleData.baseSymptom()))
        assertTrue(store.save(snapshot))
        withTimeout(10_000) { committed.await() }
        store.clear()
        release.complete(Unit)
        store.awaitPendingWrites()
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(PeriodRecords(), store.records.value)
        first.close()

        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(StorageState.SAVED, reopened.storageState.value)
        assertEquals(PeriodRecords(), reopened.records.value)
    }

    private fun open(): PillboxDatabase =
        Room.databaseBuilder(context, PillboxDatabase::class.java, DB_NAME)
            .build()
            .also { database = it }

    private fun store(
        database: PillboxDatabase,
        symptoms: SymptomDayStore = RoomSymptomDayStore(database),
        transaction: suspend (suspend () -> Unit) -> Unit = { write -> database.withTransaction { write() } },
    ): RoomPeriodStore = RoomPeriodStore(
        periods = RoomBleedingPeriodStore(database),
        symptoms = symptoms,
        clearAll = { database.maintenanceDao().clearPeriodData() },
        transaction = transaction,
    )

    private companion object {
        const val DB_NAME = "pillbox-room-period-store-test.db"
    }
}
