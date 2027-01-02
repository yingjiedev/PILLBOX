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
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun runningAndManualTagsSurviveReopenAndRetryAnUnconfirmedTagOnlyEdit() = runBlocking {
        val clock = MutableClock(SampleData.at(2027, 1, 1, 0, 5), ZoneId.of("Asia/Shanghai"))
        val timer = FakeMonotonicTimer()
        val initial = RoomFocusStore(RoomFocusSessionStore(db))
        val focus = FocusService(clock, initial, timer, bootCount = 3)
        focus.awaitLoaded()
        val running = (focus.start(60, "study") as WriteResult.Ok).value
        val manual = (focus.addManual("m", clock.today().minusDays(1), 15, "read") as WriteResult.Ok).value
        initial.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, initial.storageState.value)

        db.close()
        db = open()
        val disk = RoomFocusSessionStore(db)
        assertEquals(running, disk.runningSession())
        assertEquals(listOf(manual), disk.sessionsOn(manual.date))
        val store = RoomFocusStore(object : FocusSessionStore by disk {
            var interrupt = true
            override suspend fun upsertSession(session: FocusSession) {
                disk.upsertSession(session)
                if (session.tagId == "write" && interrupt) {
                    interrupt = false
                    error("模拟标签更正已提交但未收到确认")
                }
            }
        })
        val restored = FocusService(clock, store, timer, bootCount = 3)
        restored.awaitLoaded()
        val retag = FocusSessionEdit(manual.id, manual.date, manual.activeSeconds, "write", changeTag = true)
        assertEquals(WriteResult.Ok(manual.copy(tagId = "write")), restored.updateSession(retag))
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(running, disk.runningSession())
        repeat(2) { restored.retryStorage() }
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
        timer.advanceSeconds(60)
        clock.advanceSeconds(60)
        restored.flush()
        store.awaitPendingWrites()

        val finalStore = reopen()
        val edited = FocusService(clock, finalStore, timer, bootCount = 3)
        assertEquals(listOf(manual.copy(tagId = "write")), edited.sessionsOn(manual.date))
        val completed = edited.sessionsOn(running.date).single()
        assertEquals(FocusStatus.COMPLETED, completed.status)
        assertEquals("study", completed.tagId)
        val clearTag = FocusSessionEdit(completed.id, completed.date, completed.activeSeconds, changeTag = true)
        assertEquals(WriteResult.Ok(completed.copy(tagId = null)), edited.updateSession(clearTag))
        finalStore.awaitPendingWrites()
        val rows = reopen().sessions.value.associateBy { it.id }
        assertEquals(2, rows.size)
        assertEquals(completed.copy(tagId = null), rows[completed.id])
        assertEquals(manual.copy(tagId = "write"), rows[manual.id])
    }

    @Test
    fun manualEntryKeepsChosenDayAcrossZonesAndEditsWithoutInventingClockTimes() = runBlocking {
        val clock = MutableClock(SampleData.at(2028, 3, 1, 0, 10), ZoneId.of("Asia/Shanghai"))
        val leapDay = LocalDate.of(2028, 2, 29)
        val disk = RoomFocusStore(RoomFocusSessionStore(db))
        val service = FocusService(clock, disk, FakeMonotonicTimer())
        service.awaitLoaded()
        val entry = (service.addManual("manual", leapDay, 25) as WriteResult.Ok).value
        assertEquals(WriteResult.Ok(entry), service.addManual("manual", leapDay, 25))
        disk.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, disk.storageState.value)

        val reopened = reopen()
        val west = MutableClock(clock.now(), ZoneId.of("America/Los_Angeles"))
        val restored = FocusService(west, reopened, FakeMonotonicTimer())
        assertEquals(entry, reopened.sessions.value.single())
        assertTrue(entry.manual)
        assertEquals(480, entry.offsetMinutes)
        assertEquals(1500, restored.todaySummary().totalSeconds)
        assertEquals(0, restored.monthSummary(YearMonth.of(2028, 3)).totalSeconds)
        assertNull(RoomFocusSessionStore(db).runningSession())
        assertEquals(WriteResult.Ok(entry), restored.addManual("manual", leapDay, 25))
        val edit = FocusSessionEdit(entry.id, LocalDate.of(2027, 12, 31), 40 * 60)
        val corrected = (restored.updateSession(edit) as WriteResult.Ok).value
        reopened.awaitPendingWrites()

        val finalStore = reopen()
        val afterEdit = FocusService(clock, finalStore, FakeMonotonicTimer())
        val row = RoomFocusSessionStore(db).sessionsOn(edit.date).single()
        assertEquals(corrected, row)
        assertTrue(row.manual)
        assertEquals(entry.startedAt, row.startedAt)
        assertNull(row.displayStartedAt)
        assertNull(row.endedAt)
        assertNull(row.displayEndedAt)
        assertEquals(2400, afterEdit.monthSummary(YearMonth.from(edit.date)).totalSeconds)
        assertTrue(afterEdit.sessionsOn(leapDay).isEmpty())
        assertEquals(WriteResult.Ok(Unit), afterEdit.deleteSession(entry.id))
        finalStore.awaitPendingWrites()
        assertTrue(reopen().sessions.value.isEmpty())
    }

    @Test
    fun ambiguousManualCommitRetriesOnceWithoutTouchingTheRunningCountdown() = runBlocking {
        val clock = MutableClock(SampleData.at(2027, 1, 1, 0, 5), ZoneId.of("Asia/Shanghai"))
        val disk = RoomFocusSessionStore(db)
        val store = RoomFocusStore(object : FocusSessionStore by disk {
            var interrupt = true

            override suspend fun upsertSession(session: FocusSession) {
                disk.upsertSession(session)
                if (session.manual && interrupt) {
                    interrupt = false
                    error("模拟补记已提交但未收到确认")
                }
            }
        })
        val focus = FocusService(clock, store, FakeMonotonicTimer(), bootCount = 8)
        focus.awaitLoaded()
        val countdown = (focus.start(600) as WriteResult.Ok).value
        store.awaitPendingWrites()
        clock.advanceSeconds(1)
        val day = clock.today().minusDays(1)
        val manual = (focus.addManual("manual", day, 15) as WriteResult.Ok).value
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(countdown, disk.runningSession())
        assertEquals(listOf(manual), disk.sessionsOn(day))
        repeat(2) { focus.retryStorage() }
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, store.storageState.value)

        val restored = reopen()
        assertEquals(listOf(countdown, manual), restored.sessions.value)
        assertFalse(restored.sessions.value.first().manual)
        assertEquals(countdown, RoomFocusSessionStore(db).runningSession())
        assertEquals(900, FocusService(clock, restored).monthSummary(YearMonth.from(day)).totalSeconds)
        restored.clear()
        restored.awaitPendingWrites()
        assertTrue(reopen().sessions.value.isEmpty())
    }

    @Test
    fun deadlineSurvivesReopenButCannotCrossDeviceBoots() = runBlocking {
        val clock = MutableClock(SampleData.at(2026, 12, 31, 23, 59), ZoneId.of("Asia/Shanghai"))
        val timer = FakeMonotonicTimer()
        val first = RoomFocusStore(RoomFocusSessionStore(db))
        val focus = FocusService(clock, first, timer, bootCount = 8)
        focus.awaitLoaded()
        focus.start(60)
        timer.advanceSeconds(10)
        focus.flush()
        first.awaitPendingWrites()

        timer.advanceSeconds(20)
        val next = reopen()
        val restored = FocusService(clock, next, timer, bootCount = 8)
        assertEquals(30, restored.todaySummary().running?.elapsedSeconds)
        restored.flush()
        next.awaitPendingWrites()

        val reboot = reopen()
        FocusService(clock, reboot, FakeMonotonicTimer(), bootCount = 9).awaitLoaded()
        reboot.awaitPendingWrites()
        val paused = reopen().sessions.value.single()
        assertTrue(paused.paused)
        assertEquals(30, paused.activeSeconds)
        assertEquals(null, paused.deadlineNanos)
    }

    @Test
    fun restoredCountdownKeepsSavedProgressAndSettlesOnceAcrossNewYear() = runBlocking {
        val clock = MutableClock(SampleData.at(2026, 12, 31, 23, 59), ZoneId.of("Asia/Shanghai"))
        val firstTimer = FakeMonotonicTimer()
        val initial = RoomFocusStore(RoomFocusSessionStore(db))
        val focus = FocusService(clock, initial, firstTimer)
        focus.awaitLoaded()
        val session = (focus.start(60) as WriteResult.Ok).value
        firstTimer.advanceSeconds(20)
        clock.advanceSeconds(20)
        focus.flush()
        initial.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, initial.storageState.value)

        // 进程退出后跨年。只恢复已保存的 20 秒，重开时另起单调时钟。
        clock.advanceSeconds(3_600)
        val nextTimer = FakeMonotonicTimer()
        val disk = reopen()
        val restored = FocusService(clock, disk, nextTimer)
        restored.awaitLoaded()
        assertEquals(20, restored.todaySummary().running?.elapsedSeconds)
        clock.advanceSeconds(55)
        nextTimer.advanceSeconds(55)
        restored.flush()
        restored.flush()
        val finished = (restored.finish(session.id) as WriteResult.Ok).value
        assertEquals(60, finished.activeSeconds)
        assertEquals(FocusStatus.COMPLETED, finished.status)
        disk.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, disk.storageState.value)

        val finalStore = reopen()
        assertEquals(listOf(finished), finalStore.sessions.value)
        val after = FocusService(clock, finalStore, FakeMonotonicTimer())
        assertEquals(0, after.todaySummary().sessionCount)
        assertEquals(60, after.monthSummary(YearMonth.of(2026, 12)).totalSeconds)
        assertEquals(0, after.monthSummary(YearMonth.of(2027, 1)).totalSeconds)
        after.onDataCleared()
        after.flush()
        finalStore.awaitPendingWrites()
        assertTrue(reopen().sessions.value.isEmpty())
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
