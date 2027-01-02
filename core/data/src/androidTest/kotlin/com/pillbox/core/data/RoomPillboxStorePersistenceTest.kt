package com.pillbox.core.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import com.pillbox.core.model.store.StorageState
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.store.RoomMedicationLogStore
import com.pillbox.core.data.store.RoomPillBoardStore
import com.pillbox.core.data.store.RoomPillboxStore
import com.pillbox.core.data.store.RoomReminderSettingsStore
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.reminder.ReminderCoordinator
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.testing.FakeReminderScheduler
import com.pillbox.core.testing.SampleData
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真实磁盘数据库：药盒快照在关闭并重新打开后可读，撤销与清除会落库。
 */
@RunWith(AndroidJUnit4::class)
class RoomPillboxStorePersistenceTest {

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
    fun snapshotSurvivesCloseAndReopen() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val board = SampleData.boardA()
        val log = SampleData.baseDoseLog()
        val settings = ReminderSettings(enabled = true, time = LocalTime.of(21, 0))

        store.save(PillboxRecords(listOf(board), board.id, listOf(log), settings))
        store.awaitPendingWrites()
        first.close()
        database = null

        val reopened = store(open())
        reopened.awaitLoaded()

        assertEquals(listOf(board), reopened.records.value.boards)
        assertEquals(board.id, reopened.records.value.currentBoardId)
        assertEquals(listOf(log), reopened.records.value.logs)
        assertEquals(settings, reopened.records.value.reminderSettings)
    }

    @Test
    fun failedPlanEndRollsBackThenPersistsThroughRetryReopenAndClear() = runBlocking {
        val db = open()
        var fail = false
        val store = RoomPillboxStore(
            RoomPillBoardStore(db), RoomMedicationLogStore(db), RoomReminderSettingsStore(db),
            clearAll = { db.maintenanceDao().clearMedicationData() },
            transaction = { write ->
                db.withTransaction {
                    write()
                    check(!fail)
                }
            },
        )
        store.awaitLoaded()
        val board = SampleData.boardA()
        val log = SampleData.baseDoseLog()
        val before = PillboxRecords(
            listOf(board), board.id, listOf(log), ReminderSettings(true, LocalTime.of(21, 0)),
        )
        assertTrue(store.save(before))
        store.awaitPendingWrites()
        val ended = board.copy(lastPlannedDate = log.date)
        val after = before.copy(boards = listOf(ended))
        fail = true
        assertTrue(store.save(after))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(board, RoomPillBoardStore(db).currentBoard())
        assertEquals(log, RoomMedicationLogStore(db).logOn(board.id, log.date))

        fail = false
        repeat(2) { store.retry() }
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        db.close()
        val reopened = store(open())
        reopened.awaitLoaded()
        assertEquals(after, reopened.records.value)
        val restored = reopened.records.value.boards.single()
        assertEquals(13, restored.plannedCount)
        assertEquals(28, restored.pillCount)
        assertEquals(log.date, restored.endDate)
        reopened.clear()
        reopened.awaitPendingWrites()
        database?.close()
        val cleared = store(open())
        cleared.awaitLoaded()
        assertEquals(PillboxRecords(), cleared.records.value)
    }

    @Test
    fun undoRemovesPersistedLog() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val board = SampleData.boardA()

        store.save(PillboxRecords(listOf(board), board.id, listOf(SampleData.baseDoseLog())))
        store.awaitPendingWrites()
        store.save(PillboxRecords(listOf(board), board.id, emptyList()))
        store.awaitPendingWrites()
        first.close()
        database = null

        val reopened = store(open())
        reopened.awaitLoaded()

        assertTrue(reopened.records.value.logs.isEmpty())
    }

    @Test
    fun clearWipesPersistedRecords() = runBlocking {
        val first = open()
        val store = store(first)
        store.awaitLoaded()
        val board = SampleData.boardA()

        store.save(
            PillboxRecords(
                boards = listOf(board),
                currentBoardId = board.id,
                logs = listOf(SampleData.baseDoseLog()),
                reminderSettings = ReminderSettings(enabled = true, time = LocalTime.of(21, 0)),
            ),
        )
        store.awaitPendingWrites()
        store.clear()
        store.awaitPendingWrites()
        first.close()
        database = null

        val reopened = store(open())
        reopened.awaitLoaded()

        assertEquals(PillboxRecords(), reopened.records.value)
    }

    @Test
    fun partialWriteRollsBackAndLostConfirmationRetriesWithoutDuplicatingRows() = runBlocking {
        val db = open()
        var attempt = 0
        val store = RoomPillboxStore(
            RoomPillBoardStore(db), RoomMedicationLogStore(db), RoomReminderSettingsStore(db),
            clearAll = { db.maintenanceDao().clearMedicationData() },
            transaction = { write ->
                attempt++
                db.withTransaction {
                    write()
                    check(attempt > 1)
                }
                check(attempt > 2)
            },
        )
        store.awaitLoaded()
        val board = SampleData.boardA()
        val next = board.copy(id = "board-next", startDate = board.endDate.plusDays(1))
        val wanted = PillboxRecords(
            listOf(board, next), next.id, listOf(SampleData.baseDoseLog()),
            ReminderSettings(true, LocalTime.of(20, 45)),
        )
        store.save(wanted)
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertTrue(db.boardDao().all().isEmpty())
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(2, db.boardDao().all().size)
        repeat(2) { store.retry() }
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        db.close()
        val restored = store(open())
        restored.awaitLoaded()
        assertEquals(wanted, restored.records.value)
        val clock = FixedClock(SampleData.at(2026, 12, 24, 10, 0), ZoneId.of("Asia/Shanghai"))
        val review = PillboxService(clock, restored).monthReview(YearMonth.of(2026, 12))
        assertEquals(1, review.recordedDays)
        assertEquals(23, review.unrecordedDays)
        assertEquals(7, review.futureDays)
        assertEquals(next.id, review.slots[22].boardId)
    }

    @Test
    fun failedChangesOnlyReplaceTheReminderPlanAfterRetry() = runBlocking {
        val db = open()
        val clock = FixedClock(SampleData.at(2026, 12, 7, 10, 0), ZoneId.of("Asia/Shanghai"))
        val scheduler = FakeReminderScheduler()
        var coordinator: ReminderCoordinator? = null
        var fail = false
        val store = RoomPillboxStore(
            RoomPillBoardStore(db), RoomMedicationLogStore(db), RoomReminderSettingsStore(db),
            clearAll = { db.maintenanceDao().clearMedicationData() },
            transaction = { write ->
                db.withTransaction {
                    write()
                    check(!fail) { "SYNTHETIC_PRIVATE_VALUE" }
                }
            },
            onSaved = { coordinator?.refresh() },
        )
        store.awaitPendingWrites()
        val service = PillboxService(clock, store) { coordinator?.refresh() }
        coordinator = ReminderCoordinator(clock, scheduler, service)
        val today = clock.today()
        service.createBoard(today, 13)
        service.updateReminder(true, LocalTime.of(21, 0))
        store.awaitPendingWrites()
        assertEquals(today, scheduler.lastPlan?.dates?.first())

        suspend fun failThenRetry(action: () -> Unit) {
            val previous = scheduler.lastPlan
            fail = true
            action()
            store.awaitPendingWrites()
            assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
            assertEquals(previous, scheduler.lastPlan)
            fail = false
            repeat(2) { service.retryStorage() }
            store.awaitPendingWrites()
            assertEquals(StorageState.SAVED, store.storageState.value)
        }
        failThenRetry { service.markTaken(today) }
        assertEquals(today.plusDays(1), scheduler.lastPlan?.dates?.first())
        failThenRetry { service.undo(today) }
        assertEquals(today, scheduler.lastPlan?.dates?.first())
        val newTime = LocalTime.of(20, 45)
        failThenRetry { service.updateReminder(true, newTime) }
        assertEquals(newTime, scheduler.lastPlan?.time)
        db.close()
        val restored = store(open())
        restored.awaitLoaded()
        assertTrue(restored.records.value.logs.isEmpty())
        assertEquals(ReminderSettings(true, newTime), restored.records.value.reminderSettings)
    }

    private fun open(): PillboxDatabase =
        Room.databaseBuilder(context, PillboxDatabase::class.java, DB_NAME)
            .build()
            .also { database = it }

    private fun store(database: PillboxDatabase): RoomPillboxStore = RoomPillboxStore(
        boards = RoomPillBoardStore(database),
        logs = RoomMedicationLogStore(database),
        reminderSettings = RoomReminderSettingsStore(database),
        clearAll = { database.maintenanceDao().clearMedicationData() },
        transaction = { database.withTransaction { it() } },
    )

    private companion object {
        const val DB_NAME = "pillbox-room-pillbox-store-test.db"
    }
}
