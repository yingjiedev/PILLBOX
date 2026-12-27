package com.pillbox.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.store.RoomFocusSessionStore
import com.pillbox.core.data.store.RoomFocusStore
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusSessionEdit
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.store.FocusSessionStore
import com.pillbox.core.testing.SampleData
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomFocusStorePersistenceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "pillbox-focus-recovery-test.db"
    private lateinit var db: PillboxDatabase

    @Before
    fun setUp() {
        context.deleteDatabase(name)
        db = open()
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(name)
    }

    private fun open() = Room.databaseBuilder(context, PillboxDatabase::class.java, name).build()

    private suspend fun reopen(): RoomFocusStore {
        db.close()
        db = open()
        return RoomFocusStore(RoomFocusSessionStore(db)).also {
            it.awaitLoaded()
            assertEquals(FocusStorageState.SAVED, it.storageState.value)
        }
    }

    @Test
    fun retriedFinishAndEditReopenAsOneCorrectedSession() = runBlocking {
        val clock = MutableClock(SampleData.at(2026, 12, 7, 9, 30), ZoneId.of("Asia/Shanghai"))
        val timer = FakeMonotonicTimer()
        val disk = RoomFocusSessionStore(db)
        val store = RoomFocusStore(object : FocusSessionStore by disk {
            val unconfirmed = mutableSetOf<FocusSession>()

            override suspend fun upsertSession(session: FocusSession) {
                disk.upsertSession(session)
                if (session.status == FocusStatus.COMPLETED) {
                    check(!unconfirmed.add(session)) { "模拟提交后确认失败" }
                }
            }
        })
        val focus = FocusService(clock, store, timer)
        focus.awaitLoaded()
        val started = (focus.start(1500) as WriteResult.Ok).value
        store.awaitPendingWrites()
        timer.advanceSeconds(300)
        clock.advanceSeconds(300)
        val finished = focus.finish()
        assertEquals(finished, focus.finish())
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVE_FAILED, focus.storageState.value)
        repeat(2) { focus.retryStorage() }
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, focus.storageState.value)
        val edit = FocusSessionEdit(started.id, clock.today().minusDays(1), 480)
        val corrected = (focus.updateSession(edit) as WriteResult.Ok).value
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVE_FAILED, focus.storageState.value)
        repeat(2) { focus.retryStorage() }
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, focus.storageState.value)

        val restored = FocusService(clock, reopen(), timer)
        assertEquals(listOf(corrected), restored.sessionsOn(edit.date))
        assertEquals(480, restored.weekSummary(edit.date).totalSeconds)
        assertEquals(0, restored.todaySummary().sessionCount)
        assertEquals(null, restored.todaySummary().running)
    }

    @Test
    fun failedReadAndAmbiguousCommitRecoverOnePausedSession() = runBlocking {
        val history = SampleData.baseFocusSession()
        val disk = RoomFocusSessionStore(db)
        disk.upsertSession(history)
        val store = RoomFocusStore(object : FocusSessionStore by disk {
            var failRead = true
            var failAfterCommit = true

            override suspend fun allSessions(): List<FocusSession> {
                if (failRead) {
                    failRead = false
                    error("模拟读取失败")
                }
                return disk.allSessions()
            }

            override suspend fun upsertSession(session: FocusSession) {
                disk.upsertSession(session)
                if (failAfterCommit) {
                    failAfterCommit = false
                    error("模拟提交后确认失败")
                }
            }
        })
        store.awaitLoaded()
        assertFalse(store.isLoaded)
        store.delete(history.id)
        store.retry()
        store.awaitLoaded()
        assertTrue(store.sessions.value.single() == history)

        val paused = SampleData.cancelledFocusSession().copy(
            status = FocusStatus.RUNNING, endedAt = null, paused = true, targetSeconds = 900,
        )
        store.save(paused)
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVE_FAILED, store.storageState.value)
        store.retry()
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
        assertTrue(reopen().sessions.value == listOf(history, paused))
    }

    @Test
    fun clearAfterReadFailureDoesNotRequireDecodingHistory() = runBlocking {
        val disk = RoomFocusSessionStore(db)
        disk.upsertSession(SampleData.baseFocusSession())
        val store = RoomFocusStore(object : FocusSessionStore by disk {
            override suspend fun allSessions(): List<FocusSession> = error("模拟持续读取失败")
        })
        store.awaitLoaded()
        assertEquals(FocusStorageState.LOAD_FAILED, store.storageState.value)
        store.clear()
        val after = SampleData.cancelledFocusSession()
        store.save(after)
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
        assertTrue(reopen().sessions.value.single() == after)
    }

    @Test
    fun retriedDeleteAndClearDoNotRestoreOldRowsAfterReopen() = runBlocking {
        val history = SampleData.baseFocusSession()
        val disk = RoomFocusSessionStore(db)
        disk.upsertSession(history)
        disk.upsertSession(SampleData.cancelledFocusSession())
        val store = RoomFocusStore(object : FocusSessionStore by disk {
            var failDelete = true

            override suspend fun deleteSession(id: String) {
                if (failDelete) {
                    failDelete = false
                    error("模拟删除失败")
                }
                disk.deleteSession(id)
            }
        })
        store.awaitLoaded()
        store.delete(history.id)
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.DELETE_FAILED, store.storageState.value)
        store.retry()
        store.awaitPendingWrites()
        val restored = reopen()
        assertTrue(restored.sessions.value.single() == SampleData.cancelledFocusSession())

        restored.save(history)
        restored.clear()
        val after = history.copy(id = "f_after")
        restored.save(after)
        restored.retry()
        restored.awaitPendingWrites()
        assertTrue(reopen().sessions.value.single() == after)
    }
}
