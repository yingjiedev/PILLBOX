package com.pillbox.core.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.store.RoomBleedingAmountStore
import com.pillbox.core.data.store.RoomBleedingPeriodStore
import com.pillbox.core.data.store.RoomCommonSymptomStore
import com.pillbox.core.data.store.RoomEndCheckStore
import com.pillbox.core.data.store.RoomFocusSessionStore
import com.pillbox.core.data.store.RoomPeriodStore
import com.pillbox.core.data.store.RoomPillBoardStore
import com.pillbox.core.data.store.RoomPrivateNoteStore
import com.pillbox.core.data.store.RoomSymptomDayStore
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.CommonSymptomPreferences
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PrivateNote
import com.pillbox.core.model.period.SleepLevel
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.period.reviewMonth
import com.pillbox.core.model.store.BleedingAmountStore
import com.pillbox.core.model.store.CommonSymptomStore
import com.pillbox.core.model.store.PrivateNoteStore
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
    fun overlappingPeriodsShareOneLocalDateAndAmountCanBeEditedOrClearedIndependently() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val leap = LocalDate.of(2028, 2, 29)
        val next = leap.plusDays(1)
        val openPeriod = BleedingPeriod("open", leap)
        val records = PeriodRecords(
            periods = listOf(BleedingPeriod("closed", leap.minusDays(1), leap), openPeriod),
            symptoms = listOf(SymptomDay(leap, pain = PainLevel.MILD)),
            amounts = mapOf(leap to BleedingAmount.SPOTTING, next to BleedingAmount.LIGHT),
        )
        assertTrue(store.save(records))
        store.awaitPendingWrites()
        val edited = records.copy(
            periods = listOf(openPeriod),
            amounts = records.amounts + (leap to BleedingAmount.HEAVY),
        )
        assertTrue(store.save(edited))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        first.openHelper.readableDatabase.query("SELECT date, amount FROM bleeding_amounts ORDER BY date").use {
            assertEquals(2, it.count)
            assertTrue(it.moveToFirst())
            assertEquals("2028-02-29", it.getString(0))
            assertEquals("HEAVY", it.getString(1))
            assertTrue(it.moveToNext())
            assertEquals("2028-03-01", it.getString(0))
            assertEquals("LIGHT", it.getString(1))
        }
        first.close()

        val second = open()
        val restored = store(second)
        restored.awaitLoaded()
        assertEquals(edited, restored.records.value)
        val cleared = edited.copy(amounts = edited.amounts - leap)
        assertTrue(restored.save(cleared))
        restored.awaitPendingWrites()
        assertTrue(RoomBleedingAmountStore(second).amountsIn(leap, leap).isEmpty())
        second.close()
        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(cleared, reopened.records.value)
    }

    @Test
    fun dailyNotesSurviveReopenWithOrWithoutOtherRecordsAndCanBeClearedIndividually() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val eve = LocalDate.of(2026, 12, 31)
        val next = eve.plusDays(1)
        val one = PrivateNote("合成备注一")
        val two = PrivateNote("合成备注二")
        val initial = PeriodRecords(
            periods = listOf(BleedingPeriod("closed", eve, eve)),
            symptoms = listOf(SymptomDay(eve, pain = PainLevel.MILD)),
            amounts = mapOf(eve to BleedingAmount.LIGHT),
            notes = mapOf(eve to one, next to two),
        )
        assertTrue(store.save(initial))
        store.awaitPendingWrites()
        val edited = PrivateNote("合成更正 ' A\n第二行 🌿")
        val notesOnly = PeriodRecords(notes = mapOf(eve to edited, next to two))
        assertTrue(store.save(notesOnly))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(mapOf(eve to edited), RoomPrivateNoteStore(first).notesIn(eve, eve))
        first.close()

        val second = open()
        val restored = store(second)
        restored.awaitLoaded()
        assertEquals(notesOnly, restored.records.value)
        val cleared = initial.copy(notes = mapOf(next to two))
        assertTrue(restored.save(cleared))
        restored.awaitPendingWrites()
        assertEquals(StorageState.SAVED, restored.storageState.value)
        second.close()

        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(cleared, reopened.records.value)
    }

    @Test
    fun commonSymptomsKeepAllHiddenHistoryAndOrderingAcrossReopen() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(CommonSymptomPreferences(), store.records.value.commonPreferences)
        val eve = LocalDate.of(2026, 12, 31)
        val next = eve.plusDays(1)
        val hidden = CommonSymptomPreferences(order = CommonSymptom.entries.reversed(), visible = emptySet())
        val records = PeriodRecords(
            commonSymptoms = mapOf(
                eve to setOf(CommonSymptom.NAUSEA, CommonSymptom.BLOATING),
                next to setOf(CommonSymptom.HEADACHE, CommonSymptom.BACKACHE),
            ),
            commonPreferences = hidden,
        )
        assertTrue(store.save(records))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        val entries = first.commonSymptomDao().all()
        assertEquals(listOf("BLOATING", "NAUSEA", "BACKACHE", "HEADACHE"), entries.map { it.symptom })
        assertEquals(listOf(eve, eve, next, next), entries.map { it.date })
        val preferences = first.commonSymptomDao().preferences()
        assertEquals(hidden.order.map { it.name }, preferences.map { it.symptom })
        assertTrue(preferences.none { it.visible })
        first.close()

        val second = open()
        val restored = store(second)
        restored.awaitLoaded()
        assertEquals(records, restored.records.value)
        val configured = hidden.copy(visible = setOf(CommonSymptom.FATIGUE, CommonSymptom.HEADACHE))
        assertTrue(restored.save(records.copy(commonPreferences = configured)))
        restored.awaitPendingWrites()
        assertEquals(records.commonSymptoms, RoomCommonSymptomStore(second).commonSymptoms())
        val edited = records.copy(
            commonSymptoms = mapOf(next to setOf(CommonSymptom.BACKACHE, CommonSymptom.FATIGUE)),
            commonPreferences = configured,
        )
        assertTrue(restored.save(edited))
        restored.awaitPendingWrites()
        assertTrue(restored.save(edited))
        restored.awaitPendingWrites()
        assertEquals(StorageState.SAVED, restored.storageState.value)
        second.close()
        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(edited, reopened.records.value)
    }

    @Test
    fun endChecksSurviveReopenAndStayWithTheirOwnOpenPeriod() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        assertEquals(8, store.records.value.endCheckThreshold)
        assertTrue(store.records.value.endCheckDeferrals.isEmpty())
        val newYear = LocalDate.of(2027, 1, 1)
        val initial = BleedingPeriod("open-a", newYear.minusDays(10))
        val other = BleedingPeriod("open-b", newYear.minusDays(8))
        val records = PeriodRecords(
            periods = listOf(initial, other),
            endCheckThreshold = 5,
            endCheckDeferrals = mapOf(initial.id to newYear, other.id to newYear.plusDays(1)),
        )
        assertTrue(store.save(records))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)

        // REPLACE 旧区间后应保留快照中仍然存在的同一延期，另一段的延期可独立改变。
        val edited = records.copy(
            periods = listOf(initial.copy(startDate = initial.startDate.minusDays(1)), other),
            endCheckDeferrals = records.endCheckDeferrals + (other.id to newYear.plusDays(2)),
        )
        assertTrue(store.save(edited))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        first.close()

        val second = open()
        val restored = store(second)
        restored.awaitLoaded()
        assertEquals(edited, restored.records.value)
        val closed = edited.copy(
            periods = listOf(edited.periods.first().copy(endDate = newYear), other),
            endCheckDeferrals = edited.endCheckDeferrals - initial.id,
        )
        assertTrue(restored.save(closed))
        restored.awaitPendingWrites()
        assertEquals(closed.endCheckDeferrals, RoomEndCheckStore(second).deferrals())
        val disabled = closed.copy(
            periods = closed.periods.take(1),
            endCheckThreshold = 0,
            endCheckDeferrals = emptyMap(),
        )
        assertTrue(restored.save(disabled))
        restored.awaitPendingWrites()
        assertEquals(StorageState.SAVED, restored.storageState.value)
        second.close()

        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(disabled, reopened.records.value)
    }

    @Test
    fun interruptedEndCheckWriteRollsBackIntervalAndNotesThenRetriesTogether() = runBlocking {
        val first = open()
        var fail = false
        val store = store(first, transaction = { write ->
            first.withTransaction {
                write()
                if (fail) error("模拟结束日提示提交中断")
            }
        })
        store.awaitLoaded()
        val leapDay = LocalDate.of(2028, 2, 29)
        val period = BleedingPeriod("leap", leapDay.minusDays(10))
        val original = PeriodRecords(
            periods = listOf(period),
            notes = mapOf(leapDay to PrivateNote("合成备注")),
            endCheckThreshold = 10,
            endCheckDeferrals = mapOf(period.id to leapDay),
        )
        assertTrue(store.save(original))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)

        fail = true
        val target = PeriodRecords(periods = listOf(period.copy(endDate = leapDay)))
        assertTrue(store.save(target))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        val disk = RoomEndCheckStore(first)
        assertEquals(10, disk.threshold())
        assertEquals(original.endCheckDeferrals, disk.deferrals())
        assertEquals(original.periods, RoomBleedingPeriodStore(first).periodsOverlapping(leapDay, leapDay))
        assertEquals(original.notes, RoomPrivateNoteStore(first).notesIn(leapDay, leapDay))

        fail = false
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        first.close()
        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(StorageState.SAVED, reopened.storageState.value)
        assertEquals(target, reopened.records.value)
    }

    @Test
    fun interruptedPreferenceUpdateRollsBackDaySelectionsAndNotesBeforeRetry() = runBlocking {
        val first = open()
        val date = LocalDate.of(2028, 2, 29)
        val disk = RoomCommonSymptomStore(first)
        var fail = true
        val store = store(first, commonSymptoms = object : CommonSymptomStore by disk {
            override suspend fun setCommonPreferences(preferences: CommonSymptomPreferences) {
                disk.setCommonPreferences(preferences)
                if (fail) error("模拟偏好写入中断")
            }
        })
        store.awaitLoaded()
        val old = PeriodRecords(
            symptoms = listOf(SymptomDay(date, pain = PainLevel.NONE)),
            notes = mapOf(date to PrivateNote("合成备注")),
            commonSymptoms = mapOf(date to setOf(CommonSymptom.HEADACHE, CommonSymptom.FATIGUE)),
        )
        assertTrue(store.save(old))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        val target = PeriodRecords(
            commonSymptoms = mapOf(date to setOf(CommonSymptom.DIARRHEA)),
            commonPreferences = CommonSymptomPreferences(visible = emptySet()),
        )
        assertTrue(store.save(target))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(old.commonPreferences, disk.commonPreferences())
        assertEquals(old.commonSymptoms, disk.commonSymptoms())
        assertEquals(old.notes, RoomPrivateNoteStore(first).notesIn(date, date))
        assertEquals(old.symptoms, RoomSymptomDayStore(first).symptomsIn(date, date))
        fail = false
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        first.close()
        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(target, reopened.records.value)
    }

    @Test
    fun failedNoteRemovalRollsBackEveryPeriodTableAndRetryCommitsTogether() = runBlocking {
        val first = open()
        val disk = RoomPrivateNoteStore(first)
        val date = LocalDate.of(2028, 2, 29)
        val initial = PeriodRecords(
            periods = listOf(BleedingPeriod("open", date)),
            symptoms = listOf(SymptomDay(date, pain = PainLevel.MILD)),
            amounts = mapOf(date to BleedingAmount.LIGHT),
            notes = mapOf(date to PrivateNote("合成备注")),
        )
        var fail = true
        val store = store(first, notes = object : PrivateNoteStore by disk {
            override suspend fun deleteNote(date: LocalDate) {
                disk.deleteNote(date)
                if (fail) error("模拟删除备注后中断")
            }
        })
        store.awaitLoaded()
        assertTrue(store.save(initial))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertTrue(store.save(PeriodRecords()))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(initial.notes, disk.notesIn(date, date))
        assertEquals(initial.amounts, RoomBleedingAmountStore(first).amountsIn(date, date))
        assertEquals(initial.periods, RoomBleedingPeriodStore(first).periodsOverlapping(date, date))
        assertEquals(initial.symptoms, RoomSymptomDayStore(first).symptomsIn(date, date))
        fail = false
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        first.close()

        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(StorageState.SAVED, reopened.storageState.value)
        assertEquals(PeriodRecords(), reopened.records.value)
    }

    @Test
    fun failedAmountRemovalRollsBackPeriodAndSymptomChangesThenRetriesAsOneTransaction() = runBlocking {
        val first = open()
        val disk = RoomBleedingAmountStore(first)
        val start = LocalDate.of(2026, 12, 31)
        val end = start.plusDays(1)
        val period = BleedingPeriod("old", start, end)
        val symptom = SymptomDay(end, pain = PainLevel.NONE)
        val before = PeriodRecords(
            periods = listOf(period),
            symptoms = listOf(symptom),
            amounts = mapOf(start to BleedingAmount.LIGHT, end to BleedingAmount.MODERATE),
        )
        var fail = true
        val store = store(first, amounts = object : BleedingAmountStore by disk {
            override suspend fun deleteAmount(date: LocalDate) {
                disk.deleteAmount(date)
                if (fail) error("模拟删除出血量后写入中断")
            }
        })
        store.awaitLoaded()
        assertTrue(store.save(before))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        val after = PeriodRecords(
            periods = listOf(period.copy(endDate = start)),
            symptoms = listOf(symptom.copy(pain = PainLevel.MODERATE)),
            amounts = mapOf(start to BleedingAmount.HEAVY),
        )
        assertTrue(store.save(after))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(before.amounts, disk.amountsIn(start, end))
        assertEquals(before.periods, RoomBleedingPeriodStore(first).periodsOverlapping(start, end))
        assertEquals(symptom, RoomSymptomDayStore(first).symptomOn(end))

        fail = false
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        first.close()
        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(after, reopened.records.value)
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
        val snapshot = PeriodRecords(
            periods = listOf(SampleData.ongoingBleeding()),
            symptoms = listOf(SampleData.baseSymptom()),
            amounts = mapOf(SampleData.BASE_DATE to BleedingAmount.LIGHT),
            notes = mapOf(SampleData.BASE_DATE to PrivateNote("合成备注")),
            commonSymptoms = mapOf(SampleData.BASE_DATE to setOf(CommonSymptom.NAUSEA)),
            commonPreferences = CommonSymptomPreferences(visible = emptySet()),
        )
        assertTrue(store.save(snapshot))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(SampleData.baseSymptom(), RoomSymptomDayStore(first).symptomOn(SampleData.BASE_DATE))
        assertEquals(snapshot.amounts, RoomBleedingAmountStore(first).amountsIn(SampleData.BASE_DATE, SampleData.BASE_DATE))
        assertEquals(snapshot.notes, RoomPrivateNoteStore(first).notesIn(SampleData.BASE_DATE, SampleData.BASE_DATE))
        assertEquals(snapshot.commonSymptoms, RoomCommonSymptomStore(first).commonSymptoms())
        assertEquals(snapshot.commonPreferences, RoomCommonSymptomStore(first).commonPreferences())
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
        val snapshot = PeriodRecords(
            periods = listOf(SampleData.ongoingBleeding()),
            symptoms = listOf(SampleData.baseSymptom()),
            amounts = mapOf(SampleData.BASE_DATE to BleedingAmount.HEAVY),
            notes = mapOf(SampleData.BASE_DATE to PrivateNote("合成备注")),
            commonSymptoms = mapOf(SampleData.BASE_DATE to setOf(CommonSymptom.BLOATING)),
            commonPreferences = CommonSymptomPreferences(visible = emptySet()),
            endCheckThreshold = 5,
            endCheckDeferrals = mapOf(SampleData.ongoingBleeding().id to SampleData.BASE_DATE.plusDays(6)),
        )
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
        amounts: BleedingAmountStore = RoomBleedingAmountStore(database),
        notes: PrivateNoteStore = RoomPrivateNoteStore(database),
        commonSymptoms: CommonSymptomStore = RoomCommonSymptomStore(database),
        transaction: suspend (suspend () -> Unit) -> Unit = { write -> database.withTransaction { write() } },
    ): RoomPeriodStore = RoomPeriodStore(
        periods = RoomBleedingPeriodStore(database),
        symptoms = symptoms,
        amounts = amounts,
        notes = notes,
        commonSymptoms = commonSymptoms,
        endChecks = RoomEndCheckStore(database),
        clearAll = { database.maintenanceDao().clearPeriodData() },
        transaction = transaction,
    )

    private companion object {
        const val DB_NAME = "pillbox-room-period-store-test.db"
    }
}
