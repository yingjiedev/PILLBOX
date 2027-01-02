package com.pillbox.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.data.db.FocusTagEntity
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.storage.PillboxStorage
import com.pillbox.core.data.store.RoomFocusStore
import com.pillbox.core.data.store.RoomPillboxStore
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.medbox.NotTakenMark
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.CommonSymptomPreferences
import com.pillbox.core.model.period.PrivateNote
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.store.DataClearScope
import com.pillbox.core.model.store.DataClearTarget
import com.pillbox.core.model.store.FocusSessionStore
import com.pillbox.core.testing.FakeReminderScheduler
import com.pillbox.core.testing.SampleData
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalTime
import java.time.ZoneId

/**
 * 清除数据：先取消通知，再清空记录与设置，最后复位模块摘要。
 */
@RunWith(AndroidJUnit4::class)
class PillboxStorageClearTest {

    private lateinit var context: Context
    private var storage: PillboxStorage? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(PillboxDatabase.NAME)
    }

    @After
    fun tearDown() {
        storage?.close()
        storage = null
        context.deleteDatabase(PillboxDatabase.NAME)
    }

    @Test
    fun tagDirectoryCanBeEmptyAndOnlyFocusOrAllClearRestoresPresets() = runBlocking {
        val scheduler = FakeReminderScheduler()
        val presets = listOf(
            FocusTagEntity("reading", "阅读"),
            FocusTagEntity("study", "学习"),
            FocusTagEntity("work", "工作"),
        )
        val created = PillboxStorage.create(context, scheduler)
        storage = created
        assertEquals(presets, created.focusTags.all())
        val original = FocusTagEntity("custom", "合成标签")
        val entry = SampleData.baseFocusSession().copy(tagId = original.id)
        created.focusTags.replaceAll(listOf(original))
        created.focusSessions.upsertSession(entry)
        assertTrue(runCatching {
            created.focusTags.replaceAll(listOf(presets.first(), presets.first().copy(name = "重复标识")))
        }.isFailure)
        assertEquals(listOf(original), created.focusTags.all())
        val renamed = original.copy(name = "合成新标签")
        created.focusTags.replaceAll(listOf(renamed))
        created.dataOwner.clear(DataClearScope.MEDBOX)
        created.dataOwner.clear(DataClearScope.PERIOD)
        assertEquals(listOf(renamed), created.focusTags.all())
        assertEquals(listOf(entry), created.focusSessions.allSessions())
        created.focusTags.replaceAll(emptyList())
        created.close()

        val reopened = PillboxStorage.create(context, scheduler)
        storage = reopened
        assertTrue(reopened.focusTags.all().isEmpty())
        assertEquals(listOf(entry), reopened.focusSessions.allSessions())
        reopened.dataOwner.clear(DataClearScope.FOCUS)
        assertEquals(presets, reopened.focusTags.all())
        assertTrue(reopened.focusSessions.allSessions().isEmpty())
        reopened.focusTags.replaceAll(listOf(original))
        reopened.focusSessions.upsertSession(entry)
        reopened.dataOwner.clearAll()
        reopened.close()

        val clean = PillboxStorage.create(context, scheduler)
        storage = clean
        assertEquals(presets, clean.focusTags.all())
        assertTrue(clean.focusSessions.allSessions().isEmpty())
    }

    @Test
    fun clearAllResetsRecordsSettingsAndNotifications() = runBlocking {
        val scheduler = FakeReminderScheduler()
        val created = PillboxStorage.create(context, scheduler)
        storage = created

        created.boards.upsertBoard(SampleData.boardA())
        created.boards.setCurrentBoard(SampleData.boardA().id)
        created.medicationLogs.upsertLog(SampleData.baseDoseLog())
        created.medicationLogs.upsertNotTaken(NotTakenMark(SampleData.boardA().id, SampleData.BASE_DATE.minusDays(1)))
        created.bleedingPeriods.upsertPeriod(SampleData.ongoingBleeding())
        created.endChecks.setThreshold(10)
        created.endChecks.putDeferral(SampleData.ongoingBleeding().id, SampleData.BASE_DATE.plusDays(10))
        created.bleedingAmounts.upsertAmount(SampleData.BASE_DATE, BleedingAmount.MODERATE)
        created.privateNotes.upsertNote(SampleData.BASE_DATE, PrivateNote("合成备注"))
        created.commonSymptoms.setCommonSymptoms(SampleData.BASE_DATE, setOf(CommonSymptom.HEADACHE))
        created.commonSymptoms.setCommonPreferences(CommonSymptomPreferences(visible = emptySet()))
        created.symptomDays.upsertSymptom(SampleData.baseSymptom())
        created.focusSessions.upsertSession(SampleData.baseFocusSession())
        assertEquals(com.pillbox.core.data.db.ClearCounts(1, 2, 1, 1, 1, 1), created.clearCounts())
        created.reminderSettings.upsertSettings(
            ReminderSettings(enabled = true, time = LocalTime.of(21, 0)),
        )
        created.privacySettings.upsertSettings(
            PrivacySettings(showReminderDetailsOnLockScreen = true),
        )

        var resetCalls = 0
        created.dataOwner.register(DataClearTarget { resetCalls++ })

        created.dataOwner.clearAll()

        assertNull(created.boards.currentBoard())
        assertTrue(created.boards.boards().isEmpty())
        assertTrue(created.medicationLogs.notTakenMarks().isEmpty())
        assertTrue(
            created.medicationLogs.logsIn(SampleData.BASE_DATE, SampleData.BASE_DATE).isEmpty(),
        )
        assertTrue(
            created.bleedingPeriods
                .periodsOverlapping(SampleData.BASE_DATE.minusDays(2), SampleData.BASE_DATE)
                .isEmpty(),
        )
        assertNull(created.symptomDays.symptomOn(SampleData.BASE_DATE))
        assertTrue(created.bleedingAmounts.amountsIn(SampleData.BASE_DATE, SampleData.BASE_DATE).isEmpty())
        assertTrue(created.privateNotes.notesIn(SampleData.BASE_DATE, SampleData.BASE_DATE).isEmpty())
        assertTrue(created.commonSymptoms.commonSymptoms().isEmpty())
        assertEquals(8, created.endChecks.threshold())
        assertTrue(created.endChecks.deferrals().isEmpty())
        assertEquals(CommonSymptomPreferences(), created.commonSymptoms.commonPreferences())
        assertTrue(created.focusSessions.sessionsOn(SampleData.BASE_DATE).isEmpty())

        assertEquals(ReminderSettings(enabled = false, time = null), created.reminderSettings.settings())
        assertFalse(created.privacySettings.settings().showReminderDetailsOnLockScreen)

        assertEquals(1, scheduler.cancelAllCount)
        assertEquals(1, resetCalls)
    }

    @Test
    fun clearingMedicationKeepsPrivacyPeriodAndRunningFocusAfterReopen() = runBlocking {
        val scheduler = FakeReminderScheduler()
        val disk = PillboxStorage.create(context, scheduler)
        storage = disk
        val day = SampleData.BASE_DATE
        val board = SampleData.boardA()
        disk.boards.upsertBoard(board)
        disk.boards.setCurrentBoard(board.id)
        disk.medicationLogs.upsertLog(SampleData.baseDoseLog())
        disk.medicationLogs.upsertNotTaken(NotTakenMark(board.id, day.minusDays(1)))
        disk.reminderSettings.upsertSettings(ReminderSettings(true, LocalTime.of(21, 0)))
        disk.privacySettings.upsertSettings(PrivacySettings(true))
        val timer = SampleData.baseFocusSession().copy(
            status = FocusStatus.RUNNING, endedAt = null, paused = true, targetSeconds = 1800,
        )
        disk.focusSessions.upsertSession(timer)
        disk.bleedingPeriods.upsertPeriod(SampleData.ongoingBleeding())
        disk.endChecks.setThreshold(10)
        disk.privateNotes.upsertNote(day, PrivateNote("合成备注"))
        repeat(2) { disk.dataOwner.clear(DataClearScope.MEDBOX) }
        disk.close()

        val reopened = PillboxStorage.create(context, scheduler)
        storage = reopened
        assertNull(reopened.boards.currentBoard())
        assertTrue(reopened.boards.boards().isEmpty())
        assertTrue(reopened.medicationLogs.notTakenMarks().isEmpty())
        assertNull(reopened.medicationLogs.logOn(board.id, day))
        assertEquals(ReminderSettings(false, null), reopened.reminderSettings.settings())
        assertEquals(PrivacySettings(true), reopened.privacySettings.settings())
        assertEquals(timer, reopened.focusSessions.runningSession())
        assertEquals(listOf(SampleData.ongoingBleeding()), reopened.bleedingPeriods.periodsOverlapping(day, day))
        assertEquals(10, reopened.endChecks.threshold())
        assertEquals(mapOf(day to PrivateNote("合成备注")), reopened.privateNotes.notesIn(day, day))
        assertEquals(2, scheduler.cancelAllCount)
    }

    @Test
    fun clearingFocusStopsTimerAndDiscardsLateSaveWithoutCancellingMedication() = runBlocking {
        val scheduler = FakeReminderScheduler()
        val disk = PillboxStorage.create(context, scheduler)
        storage = disk
        val board = SampleData.boardA()
        val reminder = ReminderSettings(true, LocalTime.of(21, 0))
        val day = SampleData.BASE_DATE
        disk.boards.upsertBoard(board)
        disk.boards.setCurrentBoard(board.id)
        disk.medicationLogs.upsertLog(SampleData.baseDoseLog())
        disk.reminderSettings.upsertSettings(reminder)
        disk.privacySettings.upsertSettings(PrivacySettings(true))
        disk.symptomDays.upsertSymptom(SampleData.baseSymptom())
        disk.focusSessions.upsertSession(SampleData.baseFocusSession())
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val queue = RoomFocusStore(object : FocusSessionStore by disk.focusSessions {
            override suspend fun upsertSession(session: FocusSession) {
                entered.complete(Unit)
                release.await()
                disk.focusSessions.upsertSession(session)
            }
        })
        val clock = MutableClock(SampleData.at(2026, 12, 7, 10, 0), ZoneId.of("Asia/Shanghai"))
        val timer = FakeMonotonicTimer()
        val focus = FocusService(clock, queue, timer, bootCount = 3)
        focus.awaitLoaded()
        disk.dataOwner.register(DataClearScope.FOCUS, focus)
        focus.start(60)
        val running = queue.sessions.value.single { it.status == FocusStatus.RUNNING }
        try {
            withTimeout(5000) { entered.await() }
            disk.dataOwner.clear(DataClearScope.FOCUS)
            assertNull(focus.todaySummary().running)
            assertTrue(queue.sessions.value.isEmpty())
            timer.advanceSeconds(90)
            focus.onAlarm(running.id, requireNotNull(running.deadlineNanos))
            assertTrue(queue.sessions.value.isEmpty())
        } finally {
            release.complete(Unit)
        }
        queue.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, queue.storageState.value)
        disk.close()
        val restored = PillboxStorage.create(context, scheduler)
        storage = restored
        assertTrue(restored.focusSessions.allSessions().isEmpty())
        assertEquals(board, restored.boards.currentBoard())
        assertEquals(SampleData.baseDoseLog(), restored.medicationLogs.logOn(board.id, day))
        assertEquals(SampleData.baseSymptom(), restored.symptomDays.symptomOn(day))
        assertEquals(reminder, restored.reminderSettings.settings())
        assertEquals(PrivacySettings(true), restored.privacySettings.settings())
        assertEquals(0, scheduler.cancelAllCount)
    }

    @Test
    fun clearingOnlyPeriodDataRemovesAmountsAndKeepsOtherRecordsAfterReopen() = runBlocking {
        val scheduler = FakeReminderScheduler()
        val disk = PillboxStorage.create(context, scheduler)
        storage = disk
        val date = SampleData.BASE_DATE
        val board = SampleData.boardA()
        val mark = NotTakenMark(board.id, date)
        disk.boards.upsertBoard(board)
        disk.boards.setCurrentBoard(board.id)
        disk.medicationLogs.upsertNotTaken(mark)
        disk.focusSessions.upsertSession(SampleData.baseFocusSession())
        disk.bleedingPeriods.upsertPeriod(SampleData.ongoingBleeding())
        disk.bleedingAmounts.upsertAmount(date, BleedingAmount.SPOTTING)
        disk.endChecks.setThreshold(5)
        disk.endChecks.putDeferral(SampleData.ongoingBleeding().id, date.plusDays(6))
        disk.privateNotes.upsertNote(date.minusDays(10), PrivateNote("合成独立备注"))
        disk.privateNotes.upsertNote(date, PrivateNote("合成当日备注"))
        disk.commonSymptoms.setCommonSymptoms(date.minusDays(10), setOf(CommonSymptom.BLOATING))
        disk.commonSymptoms.setCommonPreferences(CommonSymptomPreferences(order = CommonSymptom.entries.reversed()))
        disk.symptomDays.upsertSymptom(SampleData.baseSymptom())
        disk.reminderSettings.upsertSettings(ReminderSettings(true, LocalTime.NOON))
        disk.privacySettings.upsertSettings(PrivacySettings(true))
        repeat(2) { disk.dataOwner.clear(DataClearScope.PERIOD) }
        disk.close()

        val reopened = PillboxStorage.create(context, scheduler)
        storage = reopened
        assertTrue(reopened.bleedingAmounts.amountsIn(date, date).isEmpty())
        assertTrue(reopened.privateNotes.notesIn(date.minusDays(10), date).isEmpty())
        assertTrue(reopened.commonSymptoms.commonSymptoms().isEmpty())
        assertEquals(8, reopened.endChecks.threshold())
        assertTrue(reopened.endChecks.deferrals().isEmpty())
        assertEquals(CommonSymptomPreferences(), reopened.commonSymptoms.commonPreferences())
        assertTrue(reopened.bleedingPeriods.periodsOverlapping(date, date).isEmpty())
        assertNull(reopened.symptomDays.symptomOn(date))
        assertEquals(board, reopened.boards.currentBoard())
        assertEquals(setOf(mark), reopened.medicationLogs.notTakenMarks())
        assertEquals(ReminderSettings(true, LocalTime.NOON), reopened.reminderSettings.settings())
        assertEquals(PrivacySettings(true), reopened.privacySettings.settings())
        assertEquals(listOf(SampleData.baseFocusSession()), reopened.focusSessions.allSessions())
        assertEquals(0, scheduler.cancelAllCount)
    }

    @Test
    fun lateMedicationRetryCannotDeleteNewPeriodFocusOrPrivacyAfterGlobalClear() = runBlocking {
        verifyLateMedicationRetry(DataClearScope.ALL)
    }

    @Test
    fun lateMedicationRetryCannotRestoreOldRecordsAfterMedicationOnlyClear() = runBlocking {
        verifyLateMedicationRetry(DataClearScope.MEDBOX)
    }

    private suspend fun verifyLateMedicationRetry(scope: DataClearScope) {
        val scheduler = FakeReminderScheduler()
        val disk = PillboxStorage.create(context, scheduler)
        storage = disk
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var first = true
        val store = RoomPillboxStore(
            disk.boards, disk.medicationLogs, disk.reminderSettings,
            clearAll = disk::clearMedicationData,
            transaction = { write ->
                if (first) {
                    first = false
                    error("simulate failure")
                }
                entered.complete(Unit)
                release.await()
                disk.writeSnapshot(write)
            },
        )
        store.awaitLoaded()
        disk.dataOwner.register(DataClearScope.MEDBOX, DataClearTarget { store.clear() })
        val board = SampleData.boardA()
        store.save(PillboxRecords(listOf(board), board.id, listOf(SampleData.baseDoseLog())))
        store.awaitPendingWrites()
        store.retry()
        try {
            withTimeout(5000) { entered.await() }
            disk.dataOwner.clear(scope)
            disk.symptomDays.upsertSymptom(SampleData.baseSymptom())
            disk.bleedingPeriods.upsertPeriod(SampleData.ongoingBleeding())
            disk.bleedingAmounts.upsertAmount(SampleData.BASE_DATE, BleedingAmount.LIGHT)
            disk.endChecks.setThreshold(0)
            disk.privateNotes.upsertNote(SampleData.BASE_DATE, PrivateNote("合成新备注"))
            disk.commonSymptoms.setCommonSymptoms(SampleData.BASE_DATE, setOf(CommonSymptom.BACKACHE))
            disk.commonSymptoms.setCommonPreferences(CommonSymptomPreferences(visible = emptySet()))
            disk.focusSessions.upsertSession(SampleData.baseFocusSession())
            disk.privacySettings.upsertSettings(PrivacySettings(true))
        } finally {
            release.complete(Unit)
        }
        store.awaitPendingWrites()
        disk.close()
        val restored = PillboxStorage.create(context, scheduler)
        storage = restored
        assertTrue(restored.boards.boards().isEmpty())
        assertNull(restored.medicationLogs.logOn(board.id, SampleData.BASE_DATE))
        assertEquals(SampleData.baseSymptom(), restored.symptomDays.symptomOn(SampleData.BASE_DATE))
        assertEquals(
            mapOf(SampleData.BASE_DATE to setOf(CommonSymptom.BACKACHE)),
            restored.commonSymptoms.commonSymptoms(),
        )
        assertEquals(CommonSymptomPreferences(visible = emptySet()), restored.commonSymptoms.commonPreferences())
        assertEquals(0, restored.endChecks.threshold())
        assertEquals(
            mapOf(SampleData.BASE_DATE to PrivateNote("合成新备注")),
            restored.privateNotes.notesIn(SampleData.BASE_DATE, SampleData.BASE_DATE),
        )
        assertEquals(
            mapOf(SampleData.BASE_DATE to BleedingAmount.LIGHT),
            restored.bleedingAmounts.amountsIn(SampleData.BASE_DATE, SampleData.BASE_DATE),
        )
        assertEquals(listOf(SampleData.baseFocusSession()), restored.focusSessions.allSessions())
        assertEquals(listOf(SampleData.ongoingBleeding()),
            restored.bleedingPeriods.periodsOverlapping(SampleData.BASE_DATE, SampleData.BASE_DATE))
        assertTrue(restored.privacySettings.settings().showReminderDetailsOnLockScreen)
    }

    @Test
    fun clearAllIsSafeToRepeat() = runBlocking {
        val scheduler = FakeReminderScheduler()
        val created = PillboxStorage.create(context, scheduler)
        storage = created
        var resetCalls = 0
        created.dataOwner.register(DataClearTarget { resetCalls++ })

        created.dataOwner.clearAll()
        created.dataOwner.clearAll()

        assertEquals(2, scheduler.cancelAllCount)
        assertEquals(2, resetCalls)
        assertNull(created.boards.currentBoard())
    }
}
