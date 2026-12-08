package com.pillbox.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.store.RoomBleedingPeriodStore
import com.pillbox.core.data.store.RoomFocusSessionStore
import com.pillbox.core.data.store.RoomFocusStore
import com.pillbox.core.data.store.RoomMedicationLogStore
import com.pillbox.core.data.store.RoomPillBoardStore
import com.pillbox.core.data.store.RoomPrivacySettingsStore
import com.pillbox.core.data.store.RoomReminderSettingsStore
import com.pillbox.core.data.store.RoomSymptomDayStore
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.reminder.ReminderSettings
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * 真实磁盘数据库：记录在关闭并重新打开后可读，自然键与运行中会话恢复成立。
 *
 * 关闭数据库再新建实例等价于进程重启后的首次读取。
 */
@RunWith(AndroidJUnit4::class)
class RoomStoreTest {

    private lateinit var context: Context
    private var database: PillboxDatabase? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(TEST_DB_NAME)
    }

    @After
    fun tearDown() {
        database?.close()
        database = null
        context.deleteDatabase(TEST_DB_NAME)
    }

    private fun open(): PillboxDatabase =
        Room.databaseBuilder(context, PillboxDatabase::class.java, TEST_DB_NAME)
            .build()
            .also { database = it }

    @Test
    fun recordsSurviveCloseAndReopen() = runBlocking {
        val first = open()
        val boards = RoomPillBoardStore(first)
        boards.upsertBoard(SampleData.boardA())
        boards.setCurrentBoard(SampleData.boardA().id)

        RoomMedicationLogStore(first).upsertLog(SampleData.baseDoseLog())
        RoomBleedingPeriodStore(first).upsertPeriod(SampleData.ongoingBleeding())
        RoomSymptomDayStore(first).upsertSymptom(SampleData.baseSymptom())
        RoomFocusSessionStore(first).upsertSession(SampleData.baseFocusSession())
        RoomReminderSettingsStore(first).upsertSettings(
            ReminderSettings(enabled = true, time = LocalTime.of(21, 0)),
        )
        RoomPrivacySettingsStore(first).upsertSettings(
            PrivacySettings(showReminderDetailsOnLockScreen = true),
        )

        first.close()
        database = null

        val second = open()
        val reopenedBoards = RoomPillBoardStore(second)
        assertEquals("brd_a", reopenedBoards.currentBoard()?.id)
        assertEquals(1, reopenedBoards.boards().size)

        val log = RoomMedicationLogStore(second).logOn("brd_a", SampleData.BASE_DATE)
        assertEquals(SampleData.baseDoseLog().takenAt, log?.takenAt)
        assertEquals(480, log?.offsetMinutes)

        val periods = RoomBleedingPeriodStore(second)
            .periodsOverlapping(SampleData.BASE_DATE.minusDays(2), SampleData.BASE_DATE)
        assertEquals(1, periods.size)
        assertTrue(periods.single().isOngoing)

        val symptom = RoomSymptomDayStore(second).symptomOn(SampleData.BASE_DATE)
        assertEquals(PainLevel.NONE, symptom?.pain)
        assertNull(symptom?.mood)
        assertNull(symptom?.energy)
        assertNull(symptom?.sleep)

        val sessions = RoomFocusSessionStore(second).sessionsOn(SampleData.BASE_DATE)
        assertEquals(1, sessions.size)
        assertEquals(FocusStatus.COMPLETED, sessions.single().status)
        assertEquals(25 * 60, sessions.single().activeSeconds)

        val reminder = RoomReminderSettingsStore(second).settings()
        assertTrue(reminder.enabled)
        assertEquals(LocalTime.of(21, 0), reminder.time)

        assertTrue(
            RoomPrivacySettingsStore(second).settings().showReminderDetailsOnLockScreen,
        )
    }

    @Test
    fun medicationLogUsesBoardAndDateAsNaturalKey() = runBlocking {
        val db = open()
        val boards = RoomPillBoardStore(db)
        boards.upsertBoard(SampleData.boardA())
        boards.setCurrentBoard(SampleData.boardA().id)
        val logs = RoomMedicationLogStore(db)

        val firstTakenAt = Instant.parse("2026-12-07T00:10:00Z")
        val secondTakenAt = Instant.parse("2026-12-07T01:00:00Z")
        logs.upsertLog(SampleData.baseDoseLog().copy(id = "log_07", takenAt = firstTakenAt))
        val saved = logs.upsertLog(
            SampleData.baseDoseLog().copy(id = "log_08", takenAt = secondTakenAt),
        )

        // 自然键命中时保留库内原 id，调用方可用返回值撤销。
        assertEquals("log_07", saved.id)
        val rows = logs.logsIn(SampleData.BASE_DATE, SampleData.BASE_DATE)
        assertEquals(1, rows.size)
        assertEquals("log_07", rows.single().id)
        assertEquals(secondTakenAt, rows.single().takenAt)

        logs.deleteLog(saved.id)
        assertTrue(logs.logsIn(SampleData.BASE_DATE, SampleData.BASE_DATE).isEmpty())
    }

    @Test
    fun runningSessionIsFoundEvenWhenItStartedYesterday() = runBlocking {
        val db = open()
        val sessions = RoomFocusSessionStore(db)
        val running = FocusSession(
            id = "f_running",
            date = SampleData.BASE_DATE.minusDays(1),
            startedAt = SampleData.at(2026, 12, 6, 23, 50),
            offsetMinutes = 480,
            endedAt = null,
            activeSeconds = 600,
            status = FocusStatus.RUNNING,
            paused = true,
        )
        sessions.upsertSession(running)

        val restored = sessions.runningSession()
        assertEquals("f_running", restored?.id)
        assertTrue("暂停态应随会话恢复", restored?.paused == true)
        assertEquals(600, restored?.activeSeconds)

        sessions.upsertSession(running.copy(status = FocusStatus.COMPLETED, paused = false))
        assertNull(sessions.runningSession())
    }

    @Test
    fun focusStoreRestoresPersistedSessionsAndSerializesWrites() = runBlocking {
        val db = open()
        RoomFocusSessionStore(db).upsertSession(
            SampleData.baseFocusSession().copy(targetSeconds = 25 * 60),
        )

        val store = RoomFocusStore(RoomFocusSessionStore(db))
        store.awaitLoaded()
        assertEquals(1, store.sessions.value.size)
        assertEquals(25 * 60, store.sessions.value.single().targetSeconds)

        val running = FocusSession(
            id = "f_new",
            date = SampleData.BASE_DATE,
            startedAt = SampleData.at(2026, 12, 7, 10, 0),
            offsetMinutes = 480,
            status = FocusStatus.RUNNING,
            targetSeconds = 15 * 60,
        )
        store.save(running)
        store.awaitPendingWrites()

        // 排队写入落库后，重新打开 Store 仍能读到同一段运行中会话。
        val persisted = RoomFocusSessionStore(db).runningSession()
        assertEquals("f_new", persisted?.id)
        assertEquals(15 * 60, persisted?.targetSeconds)
    }

    @Test
    fun `setCurrentBoardRejectsUnknownBoard`() = runBlocking {
        val db = open()
        val boards = RoomPillBoardStore(db)
        boards.upsertBoard(SampleData.boardA())
        boards.setCurrentBoard(SampleData.boardA().id)

        val failed = runCatching { boards.setCurrentBoard("brd_missing") }.isFailure

        assertTrue(failed)
        assertEquals("brd_a", boards.currentBoard()?.id)
    }

    @Test
    fun boardsCannotShareStartDate() = runBlocking {
        val db = open()
        val boards = RoomPillBoardStore(db)
        boards.upsertBoard(SampleData.boardA())

        val overlapping = PillBoard(
            id = "brd_same_start",
            startDate = SampleData.boardA().startDate,
            createdAt = SampleData.at(2026, 11, 25, 10, 0),
        )
        val failed = runCatching { boards.upsertBoard(overlapping) }.isFailure

        assertTrue("唯一索引应阻止同一起始日的第二块药板", failed)
        assertFalse(boards.boards().any { it.id == "brd_same_start" })
    }

    private companion object {
        const val TEST_DB_NAME = "pillbox-store-test.db"
    }
}
