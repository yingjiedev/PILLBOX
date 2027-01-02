package com.pillbox.core.data.store

import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.NotTakenMark
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.store.MedicationLogStore
import com.pillbox.core.model.store.PillBoardStore
import com.pillbox.core.model.store.ReminderSettingsStore
import com.pillbox.core.model.store.StorageState
import kotlinx.coroutines.CompletableDeferred
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomPillboxStoreTest {

    private val board = PillBoard(
        id = "board-1",
        startDate = LocalDate.of(2026, 11, 25),
        createdAt = Instant.EPOCH,
    )

    private val log = MedicationLog(
        id = "log-13",
        boardId = board.id,
        date = LocalDate.of(2026, 12, 7),
        takenAt = Instant.parse("2026-12-07T01:12:00Z"),
        offsetMinutes = 480,
    )

    private val settings = ReminderSettings(enabled = true, time = LocalTime.of(21, 0))

    @Test
    fun loadsBoardsCurrentPointerLogsAndSettings() = runTest {
        val boards = FakeBoardStore(listOf(board), board.id)
        val store = RoomPillboxStore(boards, FakeLogStore(listOf(log)), FakeSettingsStore(settings), {}, backgroundScope)

        store.awaitLoaded()

        assertEquals(
            PillboxRecords(
                boards = listOf(board),
                currentBoardId = board.id,
                logs = listOf(log),
                reminderSettings = settings,
            ),
            store.records.value,
        )
    }

    @Test
    fun conflictingCutoffIsRejectedBeforePublishingOrWritingASnapshot() = runTest {
        val boards = FakeBoardStore(listOf(board), board.id)
        val logs = FakeLogStore(listOf(log))
        val store = RoomPillboxStore(boards, logs, FakeSettingsStore(settings), {}, backgroundScope)
        store.awaitLoaded()
        val before = store.records.value
        val truncated = board.copy(lastPlannedDate = log.date.minusDays(1))
        assertFalse(store.save(before.copy(boards = listOf(truncated))))
        store.awaitPendingWrites()
        assertEquals(before, store.records.value)
        assertEquals(board, boards.currentBoard())
        assertEquals(log, logs.logs[log.id])
    }

    @Test
    fun loadDoesNotHideOrDeleteAStoredLogBeyondTheCutoff() = runTest {
        val ended = board.copy(lastPlannedDate = log.date.minusDays(1))
        val boards = FakeBoardStore(listOf(ended), ended.id)
        val logs = FakeLogStore(listOf(log))
        val store = RoomPillboxStore(boards, logs, FakeSettingsStore(settings), {}, backgroundScope)
        store.awaitLoaded()
        assertEquals(StorageState.LOAD_FAILED, store.storageState.value)
        assertFalse(store.save(PillboxRecords()))
        assertEquals(log, logs.logs[log.id])
        boards.upsertBoard(board)
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(listOf(log), store.records.value.logs)
    }

    @Test
    fun savePersistsSnapshotAndDeletesRemovedLogs() = runTest {
        val boards = FakeBoardStore(emptyList(), null)
        val logs = FakeLogStore(emptyList())
        val store = RoomPillboxStore(boards, logs, FakeSettingsStore(), {}, backgroundScope)
        store.awaitLoaded()

        store.save(PillboxRecords(listOf(board), board.id, listOf(log), settings))
        store.awaitPendingWrites()

        assertEquals(board, boards.boards.single())
        assertEquals(log, logs.logs[log.id])
        assertEquals(settings, store.records.value.reminderSettings)

        store.save(PillboxRecords(listOf(board), board.id, emptyList(), settings))
        store.awaitPendingWrites()

        assertTrue(logs.logs.isEmpty())
    }

    @Test
    fun cancellationCannotRemoveHistoryCurrentOrMoreThanOneSuccessor() = runTest {
        val old = board.copy(id = "history", startDate = board.startDate.minusDays(28))
        val next = board.copy(id = "next", startDate = board.endDate.plusDays(1))
        val another = next.copy(id = "another", startDate = next.endDate.plusDays(1))
        val boards = FakeBoardStore(listOf(old, board, next), board.id)
        val logs = FakeLogStore(listOf(log))
        val store = RoomPillboxStore(boards, logs, FakeSettingsStore(settings), {}, backgroundScope)
        store.awaitLoaded()
        val original = store.records.value
        val cancelled = original.copy(boards = listOf(old, board))
        assertFalse(store.save(original.copy(boards = listOf(board, next))))
        assertFalse(store.save(original.copy(boards = listOf(old, next), currentBoardId = next.id)))
        assertFalse(store.save(cancelled.copy(currentBoardId = old.id)))
        assertFalse(store.save(cancelled.copy(logs = emptyList())))
        assertEquals(original, store.records.value)

        val ambiguous = original.copy(boards = original.boards + another)
        assertTrue(store.save(ambiguous))
        store.awaitPendingWrites()
        assertFalse(store.save(original))
        assertFalse(store.save(cancelled))
        assertEquals(ambiguous, store.records.value)
        assertEquals(ambiguous.boards, boards.boards)
        assertEquals(listOf(log), logs.logs.values.toList())
    }

    @Test
    fun cancelledBoardCannotHaveLogsInMemoryOrOnDiskAtCommit() = runTest {
        val next = board.copy(id = "next", startDate = board.endDate.plusDays(1))
        val boards = FakeBoardStore(listOf(board, next), board.id)
        val logs = FakeLogStore(listOf(log))
        val store = RoomPillboxStore(boards, logs, FakeSettingsStore(settings), {}, backgroundScope)
        store.awaitLoaded()
        val original = store.records.value
        val cancelled = original.copy(boards = listOf(board))
        val late = log.copy(id = "late", boardId = next.id, date = next.startDate)
        logs.upsertLog(late)
        assertTrue(store.save(cancelled))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(original.boards, boards.boards)
        assertEquals(late, logs.logs[late.id])
        val reopened = RoomPillboxStore(boards, logs, FakeSettingsStore(settings), {}, backgroundScope)
        reopened.awaitLoaded()
        assertFalse(reopened.save(cancelled))
        assertFalse(reopened.save(cancelled.copy(logs = listOf(log, late))))
        assertEquals(original.copy(logs = listOf(log, late)), reopened.records.value)
    }

    @Test
    fun deletionMustMatchOneRowAndRetriesDoNotRemoveTheReplacement() = runTest {
        val next = board.copy(id = "next", startDate = board.endDate.plusDays(1))
        val boards = FakeBoardStore(listOf(board, next), board.id)
        var refusals = 1
        val disk = object : PillBoardStore by boards {
            override suspend fun deletePlannedBoard(currentBoardId: String, boardId: String): Boolean =
                refusals-- <= 0 && boards.deletePlannedBoard(currentBoardId, boardId)
        }
        val store = RoomPillboxStore(disk, FakeLogStore(listOf(log)), FakeSettingsStore(settings), {}, backgroundScope)
        store.awaitLoaded()
        val cancelled = store.records.value.copy(boards = listOf(board))
        assertTrue(store.save(cancelled))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(listOf(board, next), boards.boards)
        val replacement = next.copy(id = "replacement")
        assertTrue(store.save(cancelled.copy(boards = listOf(board, replacement))))
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(listOf(board, replacement), boards.boards)
        assertEquals(board.id, boards.currentId)
    }

    @Test
    fun replacingSnapshotsSwitchesTakenAndNotTakenAndUndoOnlyRemovesTheSelectedDay() = runTest {
        val boards = FakeBoardStore(listOf(board), board.id)
        val logs = FakeLogStore(listOf(log))
        val other = NotTakenMark(board.id, log.date.minusDays(1))
        val mark = NotTakenMark(board.id, log.date)
        logs.marks += other
        val store = RoomPillboxStore(boards, logs, FakeSettingsStore(settings), {}, backgroundScope)
        store.awaitLoaded()
        val taken = store.records.value
        assertEquals(setOf(other), taken.notTaken)
        val skipped = taken.copy(logs = emptyList(), notTaken = setOf(other, mark))
        repeat(2) { assertTrue(store.save(skipped)) }
        store.awaitPendingWrites()
        assertTrue(logs.logs.isEmpty())
        assertEquals(skipped.notTaken, logs.marks)
        assertTrue(store.save(taken))
        store.awaitPendingWrites()
        assertEquals(log, logs.logs[log.id])
        assertEquals(setOf(other), logs.marks)
        assertTrue(store.save(skipped))
        store.awaitPendingWrites()
        assertTrue(store.save(skipped.copy(notTaken = setOf(other))))
        store.awaitPendingWrites()
        assertTrue(logs.logs.isEmpty())
        assertEquals(setOf(other), logs.marks)
        assertEquals(StorageState.SAVED, store.storageState.value)
    }

    @Test
    fun conflictingOrOutOfRangeMarksAreNeverPublishedOrSilentlyDropped() = runTest {
        val boards = FakeBoardStore(listOf(board), board.id)
        val logs = FakeLogStore(listOf(log))
        val store = RoomPillboxStore(boards, logs, FakeSettingsStore(), {}, backgroundScope)
        store.awaitLoaded()
        val before = store.records.value
        val mark = NotTakenMark(board.id, log.date)
        assertFalse(store.save(before.copy(notTaken = setOf(mark))))
        assertFalse(store.save(before.copy(notTaken = setOf(mark.copy(boardId = "missing")))))
        assertFalse(store.save(before.copy(notTaken = setOf(mark.copy(date = board.startDate.minusDays(1))))))
        val ended = board.copy(lastPlannedDate = log.date)
        assertFalse(store.save(before.copy(boards = listOf(ended), notTaken = setOf(mark.copy(date = log.date.plusDays(1))))))
        assertEquals(before, store.records.value)

        logs.marks += mark
        val reopened = RoomPillboxStore(boards, logs, FakeSettingsStore(), {}, backgroundScope)
        reopened.awaitLoaded()
        assertEquals(StorageState.LOAD_FAILED, reopened.storageState.value)
        assertFalse(reopened.save(PillboxRecords()))
        assertEquals(setOf(mark), logs.marks)
        assertEquals(log, logs.logs[log.id])
    }

    @Test
    fun successorWithANotTakenMarkCannotBeDeletedEvenIfTheMarkArrivesAfterLoading() = runTest {
        val next = board.copy(id = "next", startDate = board.endDate.plusDays(1))
        val boards = FakeBoardStore(listOf(board, next), board.id)
        val logs = FakeLogStore()
        val store = RoomPillboxStore(boards, logs, FakeSettingsStore(), {}, backgroundScope)
        store.awaitLoaded()
        val cancelled = store.records.value.copy(boards = listOf(board))
        val mark = NotTakenMark(next.id, next.startDate)
        logs.marks += mark
        assertTrue(store.save(cancelled))
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(listOf(board, next), boards.boards)
        assertEquals(setOf(mark), logs.marks)
        val restarted = RoomPillboxStore(boards, logs, FakeSettingsStore(), {}, backgroundScope)
        restarted.awaitLoaded()
        assertFalse(restarted.save(cancelled))
        assertEquals(setOf(mark), restarted.records.value.notTaken)
    }

    @Test
    fun clearDropsQueuedWritesAndResetsSnapshot() = runTest {
        val boards = FakeBoardStore(listOf(board), board.id)
        val logs = FakeLogStore(listOf(log))
        var cleared = 0
        val store = RoomPillboxStore(
            boards = boards,
            logs = logs,
            reminderSettings = FakeSettingsStore(settings),
            clearAll = {
                cleared++
                boards.boards.clear()
                boards.currentId = null
                logs.logs.clear()
            },
            scope = backgroundScope,
        )
        store.awaitLoaded()

        store.save(PillboxRecords(listOf(board), board.id, listOf(log), settings))
        store.clear()
        store.awaitPendingWrites()

        assertEquals(1, cleared)
        assertEquals(PillboxRecords(), store.records.value)
        assertTrue(logs.logs.isEmpty())
    }

    @Test
    fun writeBeforeLoadIsRejected() = runTest {
        val boards = FakeBoardStore(listOf(board), board.id)
        val logs = FakeLogStore(listOf(log))
        val settingsStore = FakeSettingsStore(settings)
        val store = RoomPillboxStore(boards, logs, settingsStore, {}, backgroundScope)

        // 首次加载完成前不接收写入：此时快照是空的，接受会用默认值覆盖库里的提醒设置，
        // 差集删除也会对着空基线算。
        val accepted = store.save(PillboxRecords(reminderSettings = ReminderSettings(enabled = false, time = null)))
        store.awaitPendingWrites()

        assertFalse(accepted)
        assertEquals(settings, settingsStore.value)
        assertEquals(listOf(board), boards.boards)
        assertEquals(log, logs.logs[log.id])
        assertEquals(
            PillboxRecords(listOf(board), board.id, listOf(log), settings),
            store.records.value,
        )
    }

    @Test
    fun writeFailureIsImmediateAndNewerSnapshotSupersedesIt() = runTest {
        val errors = mutableListOf<Throwable>()
        val logs = FakeLogStore()
        val failingLogs = object : MedicationLogStore by logs {
            override suspend fun upsertLog(log: MedicationLog): MedicationLog =
                throw IllegalStateException("disk full")
        }
        val store = RoomPillboxStore(
            boards = FakeBoardStore(emptyList(), null),
            logs = failingLogs,
            reminderSettings = FakeSettingsStore(),
            clearAll = {},
            scope = backgroundScope,
            onWriteError = { errors += it },
        )
        store.awaitLoaded()

        assertTrue(store.save(PillboxRecords(listOf(board), board.id, listOf(log), settings)))
        store.awaitPendingWrites()

        // 落库失败被上报，进程不崩。
        assertEquals(1, errors.size)
        assertEquals(StorageState.SAVE_FAILED, store.storageState.value)
        assertEquals("SAVE_FAILED", errors.single().message)
        assertEquals(null, errors.single().cause)
        assertTrue(store.save(PillboxRecords(listOf(board), board.id, emptyList(), settings)))
        store.retry()
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertTrue(logs.logs.isEmpty())
    }

    @Test
    fun initialReadFailureBlocksWritesAndRetryRecoversHistory() = runTest {
        val boards = FakeBoardStore(listOf(board), board.id)
        var reads = 0
        val disk = object : PillBoardStore by boards {
            override suspend fun boards(): List<PillBoard> {
                check(++reads > 1)
                return boards.boards()
            }
        }
        val store = RoomPillboxStore(disk, FakeLogStore(listOf(log)), FakeSettingsStore(settings), {}, backgroundScope)
        store.awaitLoaded()
        assertEquals(StorageState.LOAD_FAILED, store.storageState.value)
        assertFalse(store.save(PillboxRecords()))
        repeat(2) { store.retry() }
        store.awaitLoaded()
        assertEquals(2, reads)
        assertEquals(PillboxRecords(listOf(board), board.id, listOf(log), settings), store.records.value)
    }

    @Test
    fun lateFailureCannotRestoreUndoneDoseOrOldBoard() = runTest {
        val boards = FakeBoardStore(listOf(board), board.id)
        val logs = FakeLogStore()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val delayed = object : MedicationLogStore by logs {
            override suspend fun upsertLog(log: MedicationLog): MedicationLog {
                logs.upsertLog(log)
                entered.complete(Unit)
                release.await()
                error("ambiguous commit")
            }
        }
        val store = RoomPillboxStore(boards, delayed, FakeSettingsStore(), {}, backgroundScope)
        store.awaitLoaded()
        store.save(PillboxRecords(listOf(board), board.id, listOf(log)))
        entered.await()
        val next = board.copy(id = "new", startDate = board.endDate.plusDays(1))
        val last = board.copy(id = "last", startDate = next.endDate.plusDays(1))
        store.save(PillboxRecords(listOf(board, next), next.id))
        val wanted = PillboxRecords(listOf(board, next, last), last.id, emptyList(), settings)
        store.save(wanted)
        release.complete(Unit)
        store.awaitPendingWrites()
        assertEquals(StorageState.SAVED, store.storageState.value)
        assertEquals(wanted.boards, boards.boards)
        assertEquals(last.id, boards.currentId)
        assertTrue(logs.logs.isEmpty())
    }

    @Test
    fun clearBlocksLaterWritesUntilRetryAndIgnoresLateSave() = runTest {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var clears = 0
        var disk: String? = null
        val queue = SnapshotQueue("", backgroundScope, { "" }, {
            if (it == "old") {
                entered.complete(Unit)
                gate.await()
            }
            disk = it
        }, { check(++clears > 1); disk = null }, {})
        queue.awaitLoaded()
        queue.save("old")
        entered.await()
        queue.clear()
        queue.save("new")
        gate.complete(Unit)
        queue.awaitPendingWrites()
        assertEquals(StorageState.CLEAR_FAILED, queue.storageState.value)
        assertEquals("new", queue.records.value)
        repeat(2) { queue.retry() }
        queue.awaitPendingWrites()
        assertEquals(2, clears)
        assertEquals("new", disk)
    }

    @Test
    fun failingObserversCannotStallTheNextSaveOrRetry() = runTest {
        var attempts = 0
        var saved = ""
        val queue = SnapshotQueue("", backgroundScope, { "" }, {
            check(++attempts > 1)
            saved = it
        }, {}, { error("diagnostic") }, { error("notification") })
        queue.awaitLoaded()
        queue.save("change")
        queue.awaitPendingWrites()
        assertEquals(StorageState.SAVE_FAILED, queue.storageState.value)
        queue.retry()
        queue.awaitPendingWrites()
        assertEquals(StorageState.SAVED, queue.storageState.value)
        assertEquals("change", saved)
    }

    private class FakeBoardStore(
        initialBoards: List<PillBoard>,
        var currentId: String?,
    ) : PillBoardStore {
        val boards: MutableList<PillBoard> = initialBoards.toMutableList()

        override suspend fun currentBoard(): PillBoard? = boards.firstOrNull { it.id == currentId }

        override suspend fun boards(): List<PillBoard> = boards.toList()

        override suspend fun upsertBoard(board: PillBoard) {
            boards.removeAll { it.id == board.id }
            boards += board
        }

        override suspend fun setCurrentBoard(boardId: String) {
            currentId = boardId
        }

        override suspend fun deletePlannedBoard(currentBoardId: String, boardId: String): Boolean {
            val current = currentBoard() ?: return false
            val next = boards.singleOrNull { it.startDate > current.startDate } ?: return false
            return current.id == currentBoardId && next.id == boardId && boards.remove(next)
        }
    }

    private class FakeLogStore(
        val logs: MutableMap<String, MedicationLog> = mutableMapOf(),
    ) : MedicationLogStore {
        constructor(logs: List<MedicationLog>) : this(logs.associateBy { it.id }.toMutableMap())

        val marks = mutableSetOf<NotTakenMark>()

        override suspend fun notTakenMarks(): Set<NotTakenMark> = marks.toSet()

        override suspend fun upsertNotTaken(mark: NotTakenMark) {
            marks += mark
        }

        override suspend fun deleteNotTaken(mark: NotTakenMark) {
            marks -= mark
        }

        override suspend fun logOn(boardId: String, date: LocalDate): MedicationLog? =
            logs.values.firstOrNull { it.boardId == boardId && it.date == date }

        override suspend fun logsIn(from: LocalDate, to: LocalDate): List<MedicationLog> =
            logs.values.filter { it.date in from..to }

        override suspend fun upsertLog(log: MedicationLog): MedicationLog = log.also { logs[it.id] = it }

        override suspend fun deleteLog(id: String) {
            logs.remove(id)
        }
    }

    private class FakeSettingsStore(
        var value: ReminderSettings = ReminderSettings(enabled = false, time = null),
    ) : ReminderSettingsStore {
        override suspend fun settings(): ReminderSettings = value

        override suspend fun upsertSettings(settings: ReminderSettings) {
            value = settings
        }
    }
}
