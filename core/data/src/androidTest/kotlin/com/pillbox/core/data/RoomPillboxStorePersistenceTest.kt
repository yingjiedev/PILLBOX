package com.pillbox.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.store.RoomMedicationLogStore
import com.pillbox.core.data.store.RoomPillBoardStore
import com.pillbox.core.data.store.RoomPillboxStore
import com.pillbox.core.data.store.RoomReminderSettingsStore
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.testing.SampleData
import java.time.LocalTime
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

    private fun open(): PillboxDatabase =
        Room.databaseBuilder(context, PillboxDatabase::class.java, DB_NAME)
            .build()
            .also { database = it }

    private fun store(database: PillboxDatabase): RoomPillboxStore = RoomPillboxStore(
        boards = RoomPillBoardStore(database),
        logs = RoomMedicationLogStore(database),
        reminderSettings = RoomReminderSettingsStore(database),
        clearAll = { database.maintenanceDao().clearAll() },
    )

    private companion object {
        const val DB_NAME = "pillbox-room-pillbox-store-test.db"
    }
}
