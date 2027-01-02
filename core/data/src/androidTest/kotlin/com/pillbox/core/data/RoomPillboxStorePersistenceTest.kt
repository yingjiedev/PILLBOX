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
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.medbox.NotTakenMark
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
import org.junit.Assert.assertFalse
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
    fun correctionCanReuseTheSuccessorsOldStartDateAndKeepBothIdsAfterReopen() = runBlocking {
        val db = open()
        val disk = store(db)
        disk.awaitLoaded()
        val clock = FixedClock(SampleData.at(2026, 12, 7, 10, 0), ZoneId.of("Asia/Shanghai"))
        val service = PillboxService(clock, disk)
        val current = (service.createBoard(clock.today(), 13, continuous = true) as WriteResult.Ok).value
        disk.awaitPendingWrites()
        assertEquals(StorageState.SAVED, disk.storageState.value)
        val next = disk.records.value.boards.single { it.id != current.id }
        assertEquals(current.endDate.plusDays(1), next.startDate)

        // 先落盘两个互不重叠的日期，再让当前板使用后继板原来的唯一索引值。
        val preview = (service.previewBoardCorrection(current.id, next.startDate) as WriteResult.Ok).value
        assertTrue(preview.canConfirm)
        assertTrue(service.confirmBoardCorrection(preview) is WriteResult.Ok)
        disk.awaitPendingWrites()
        assertEquals(StorageState.SAVED, disk.storageState.value)
        db.close()

        val reopened = store(open())
        reopened.awaitLoaded()
        val corrected = current.copy(startDate = next.startDate)
        val successor = next.copy(startDate = corrected.endDate.plusDays(1))
        assertEquals(listOf(corrected, successor), reopened.records.value.boards)
        assertEquals(current.id, reopened.records.value.currentBoardId)
        assertTrue(PillboxService(clock, reopened).boardView(null).continuous)
    }

    @Test
    fun legacyPlanRollsAcrossOfflineMonthsAndCanStopAfterReopenWithoutLosingHistory() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        val first = open()
        val disk = store(first)
        disk.awaitLoaded()
        val historical = SampleData.boardA()
        val current = SampleData.boardB()
        val log = SampleData.baseDoseLog()
        val settings = ReminderSettings(true, LocalTime.of(21, 0))
        val initial = PillboxRecords(listOf(historical, current), current.id, listOf(log), settings)
        assertTrue(disk.save(initial))
        disk.awaitPendingWrites()
        val service = PillboxService(FixedClock(SampleData.at(2026, 12, 24, 10, 0), zone), disk)
        assertFalse(service.boardView(null).continuous)
        assertTrue(service.setContinuous(current.id, true) is WriteResult.Ok)
        disk.awaitPendingWrites()
        assertEquals(StorageState.SAVED, disk.storageState.value)
        val firstSuccessor = disk.records.value.boards.last()
        first.close()

        val resumed = current.startDate.plusDays(4 * 28L + 5)
        val clock = FixedClock(resumed.atTime(10, 0).atZone(zone).toInstant(), zone)
        val second = open()
        val offline = store(second)
        offline.awaitLoaded()
        val restarted = PillboxService(clock, offline)
        assertTrue(restarted.rollContinuous() is WriteResult.Ok)
        offline.awaitPendingWrites()
        assertEquals(StorageState.SAVED, offline.storageState.value)
        val rolled = offline.records.value
        assertEquals(
            listOf(historical.startDate) + (0L..5L).map { current.startDate.plusDays(it * 28) },
            rolled.boards.map { it.startDate },
        )
        assertEquals(firstSuccessor, rolled.boards[2])
        val active = rolled.boards[5]
        assertEquals(active.id, rolled.currentBoardId)
        assertEquals(listOf(log), rolled.logs)
        second.close()

        val third = open()
        val restored = store(third)
        restored.awaitLoaded()
        assertEquals(rolled, restored.records.value)
        val afterRestart = PillboxService(clock, restored)
        assertTrue(afterRestart.boardView(null).continuous)
        assertEquals(6, afterRestart.boardView(null).todaySlot?.index)
        assertTrue(afterRestart.setContinuous(active.id, false) is WriteResult.Ok)
        restored.awaitPendingWrites()
        assertEquals(StorageState.SAVED, restored.storageState.value)
        third.close()

        val stopped = store(open())
        stopped.awaitLoaded()
        assertEquals(rolled.copy(boards = rolled.boards.dropLast(1)), stopped.records.value)
        val view = PillboxService(clock, stopped).boardView(null)
        assertFalse(view.continuous)
        assertEquals(active.id, view.board?.id)
        assertEquals(5, view.history.size)
        assertEquals(settings, view.reminderSettings)
        assertEquals(listOf(log), stopped.records.value.logs)
    }

    @Test
    fun cancellingPlannedBoardRollsBackRetriesAndSurvivesReopen() = runBlocking {
        val db = open()
        val old = SampleData.boardA()
        val current = SampleData.boardB()
        val next = current.copy(id = "future", startDate = current.endDate.plusDays(1))
        val historical = SampleData.baseDoseLog()
        val recent = historical.copy(
            id = "recent", boardId = current.id, date = current.startDate,
            takenAt = SampleData.at(2026, 12, 23, 9, 12),
        )
        val before = PillboxRecords(
            listOf(old, current, next), current.id, listOf(historical, recent),
            ReminderSettings(true, LocalTime.of(20, 45)),
        )
        val initial = store(db)
        initial.awaitLoaded()
        assertTrue(initial.save(before))
        initial.awaitPendingWrites()
        assertEquals(StorageState.SAVED, initial.storageState.value)

        var attempt = 0
        val writer = RoomPillboxStore(
            RoomPillBoardStore(db), RoomMedicationLogStore(db), RoomReminderSettingsStore(db),
            clearAll = { db.maintenanceDao().clearMedicationData() },
            transaction = { write ->
                attempt++
                db.withTransaction {
                    write()
                    check(attempt > 1) // 删除后、提交前中断，必须回滚。
                }
                check(attempt > 2) // 提交成功但回执丢失，重试不能再删一块板。
            },
        )
        writer.awaitLoaded()
        assertEquals(before, writer.records.value)
        val after = before.copy(boards = listOf(old, current))
        assertTrue(writer.save(after))
        writer.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, writer.storageState.value)
        assertEquals(before.boards.reversed(), RoomPillBoardStore(db).boards())
        writer.retry()
        writer.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, writer.storageState.value)
        assertEquals(after.boards.reversed(), RoomPillBoardStore(db).boards())
        writer.retry()
        writer.awaitPendingWrites()
        assertEquals(StorageState.SAVED, writer.storageState.value)
        db.close()
        val restored = store(open())
        restored.awaitLoaded()
        assertEquals(after, restored.records.value)
    }

    @Test
    fun deletionChecksThePointerUniqueSuccessorAndAllLogsInRoom() = runBlocking {
        val db = open()
        val boards = RoomPillBoardStore(db)
        val old = SampleData.boardA()
        val current = SampleData.boardB()
        val next = current.copy(id = "future", startDate = current.endDate.plusDays(1))
        val another = next.copy(id = "another", startDate = next.endDate.plusDays(1))
        val logs = RoomMedicationLogStore(db)
        boards.upsertBoard(old)
        boards.upsertBoard(current)
        boards.upsertBoard(next)
        boards.setCurrentBoard(current.id)
        assertFalse(boards.deletePlannedBoard(current.id, old.id))
        assertFalse(boards.deletePlannedBoard(current.id, current.id))
        assertFalse(boards.deletePlannedBoard(old.id, next.id))
        val dose = SampleData.baseDoseLog().copy(boardId = next.id, date = next.startDate)
        logs.upsertLog(dose)
        assertFalse(boards.deletePlannedBoard(current.id, next.id))
        assertEquals(dose, logs.logOn(next.id, dose.date))
        logs.deleteLog(dose.id)
        boards.upsertBoard(another)
        assertFalse(boards.deletePlannedBoard(current.id, next.id))
        assertFalse(boards.deletePlannedBoard(current.id, another.id))
        assertEquals(listOf(another, next, current, old), boards.boards())
        assertEquals(current, boards.currentBoard())
    }

    @Test
    fun switchingTakenStatusRollsBackAsOneWriteAndUndoSurvivesReopen() = runBlocking {
        val db = open()
        val logs = RoomMedicationLogStore(db)
        val board = SampleData.boardA()
        val log = SampleData.baseDoseLog()
        val mark = NotTakenMark(board.id, log.date)
        val other = mark.copy(date = log.date.minusDays(1))
        val taken = PillboxRecords(listOf(board), board.id, listOf(log), notTaken = setOf(other))
        val notTaken = taken.copy(logs = emptyList(), notTaken = setOf(mark, other))
        var interrupt = false
        val writer = RoomPillboxStore(
            RoomPillBoardStore(db), logs, RoomReminderSettingsStore(db),
            clearAll = { db.maintenanceDao().clearMedicationData() },
            transaction = { write ->
                db.withTransaction {
                    write()
                    check(!interrupt)
                }
            },
        )
        writer.awaitLoaded()
        assertTrue(writer.save(taken))
        writer.awaitPendingWrites()
        assertEquals(StorageState.SAVED, writer.storageState.value)

        suspend fun verifySwitch(before: PillboxRecords, after: PillboxRecords) {
            interrupt = true
            assertTrue(writer.save(after))
            writer.awaitPendingWrites()
            assertEquals(StorageState.SAVE_FAILED, writer.storageState.value)
            assertEquals(before.logs, logs.logsIn(board.startDate, board.endDate))
            assertEquals(before.notTaken, logs.notTakenMarks())
            interrupt = false
            writer.retry()
            writer.awaitPendingWrites()
            assertEquals(StorageState.SAVED, writer.storageState.value)
            assertEquals(after.logs, logs.logsIn(board.startDate, board.endDate))
            assertEquals(after.notTaken, logs.notTakenMarks())
        }
        verifySwitch(taken, notTaken)
        verifySwitch(notTaken, taken)
        assertTrue(writer.save(notTaken))
        writer.awaitPendingWrites()
        db.close()

        val second = open()
        val reopened = store(second)
        reopened.awaitLoaded()
        assertEquals(notTaken, reopened.records.value)
        val undone = notTaken.copy(notTaken = setOf(other))
        assertTrue(reopened.save(undone))
        reopened.awaitPendingWrites()
        second.close()
        val restored = store(open())
        restored.awaitLoaded()
        assertEquals(undone, restored.records.value)
        restored.clear()
        restored.awaitPendingWrites()
        assertEquals(StorageState.SAVED, restored.storageState.value)
        database?.close()
        val cleared = store(open())
        cleared.awaitLoaded()
        assertEquals(PillboxRecords(), cleared.records.value)
    }

    @Test
    fun notTakenMarksRequireABoardAndProtectTheSuccessorWithoutCreatingTakenTimes() = runBlocking {
        val db = open()
        val boards = RoomPillBoardStore(db)
        val logs = RoomMedicationLogStore(db)
        val current = SampleData.boardA()
        val next = SampleData.boardB()
        val mark = NotTakenMark(next.id, next.startDate)
        assertTrue(runCatching { logs.upsertNotTaken(mark) }.isFailure)
        boards.upsertBoard(current)
        boards.upsertBoard(next)
        boards.setCurrentBoard(current.id)
        repeat(2) { logs.upsertNotTaken(mark) }
        assertEquals(setOf(mark), logs.notTakenMarks())
        assertTrue(logs.logsIn(current.startDate, next.endDate).isEmpty())
        assertFalse(boards.deletePlannedBoard(current.id, next.id))
        val dose = SampleData.baseDoseLog().copy(boardId = next.id, date = mark.date)
        logs.upsertLog(dose)
        assertTrue(logs.notTakenMarks().isEmpty())
        assertEquals(dose, logs.logOn(next.id, mark.date))
        logs.upsertNotTaken(mark)
        assertTrue(logs.logsIn(current.startDate, next.endDate).isEmpty())
        assertEquals(setOf(mark), logs.notTakenMarks())
        repeat(2) { logs.deleteNotTaken(mark) }
        assertTrue(boards.deletePlannedBoard(current.id, next.id))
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
