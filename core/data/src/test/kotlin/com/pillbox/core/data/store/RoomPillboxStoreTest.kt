package com.pillbox.core.data.store

import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.store.MedicationLogStore
import com.pillbox.core.model.store.PillBoardStore
import com.pillbox.core.model.store.ReminderSettingsStore
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
    }

    private class FakeLogStore(
        val logs: MutableMap<String, MedicationLog> = mutableMapOf(),
    ) : MedicationLogStore {
        constructor(logs: List<MedicationLog>) : this(logs.associateBy { it.id }.toMutableMap())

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
