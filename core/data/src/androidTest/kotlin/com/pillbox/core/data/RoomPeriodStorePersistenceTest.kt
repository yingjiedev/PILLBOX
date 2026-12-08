package com.pillbox.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.store.RoomBleedingPeriodStore
import com.pillbox.core.data.store.RoomPeriodStore
import com.pillbox.core.data.store.RoomSymptomDayStore
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.SleepLevel
import com.pillbox.core.model.period.SymptomDay
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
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

        val reopened = store(open())
        reopened.awaitLoaded()

        assertTrue(reopened.records.value.symptoms.isEmpty())
        assertNull(RoomSymptomDayStore(open()).symptomOn(LocalDate.of(2026, 12, 7)))
    }

    @Test
    fun bleedingPeriodsSurviveCloseAndReopen() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val period = com.pillbox.core.model.period.BleedingPeriod(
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

    private fun open(): PillboxDatabase =
        Room.databaseBuilder(context, PillboxDatabase::class.java, DB_NAME)
            .build()
            .also { database = it }

    private fun store(database: PillboxDatabase): RoomPeriodStore = RoomPeriodStore(
        periods = RoomBleedingPeriodStore(database),
        symptoms = RoomSymptomDayStore(database),
        clearAll = { database.maintenanceDao().clearPeriodData() },
    )

    private companion object {
        const val DB_NAME = "pillbox-room-period-store-test.db"
    }
}
