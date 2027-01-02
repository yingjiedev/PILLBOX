package com.pillbox.app.reminder

import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.reminder.RefillDecision
import com.pillbox.core.model.reminder.RefillSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RefillSchedulerTest {
    @get:Rule val files = TemporaryFolder()
    private val start = Instant.parse("2028-02-29T05:59:00Z")
    private val clock = MutableClock(start, ZoneId.of("Asia/Shanghai"))
    private val board = PillBoard("first", LocalDate.of(2028, 2, 5), createdAt = start)
    private val settings = RefillSettings(true, 3, LocalTime.of(14, 0))
    private val platform = FakePlatform()
    private var current: RefillBoard? = RefillBoard(board, nextBoardConfirmed = false, planEnded = false)
    private fun scheduler() = RefillScheduler(RefillStore(files.root), platform, clock) { current }

    @Test
    fun clearFailureRestoresSettingsAndSuccessRemovesThem() {
        val scheduler = scheduler()
        val saved = scheduler.update(settings).getOrThrow()
        scheduler.beginClear()
        assertTrue(scheduler.refresh().isFailure)
        assertNull(platform.pending)
        scheduler.finishClear(false)
        assertEquals(saved, scheduler.refresh().getOrThrow())
        scheduler.beginClear()
        scheduler.finishClear(true)
        assertEquals(RefillSnapshot(), scheduler.read().getOrThrow())
        assertNull(platform.pending)
    }

    @Test
    fun prepareWithoutEnablingAndRejectStaleSettingsAfterChange() {
        val snapshot = scheduler().decide(board.id, 1, RefillDecision.PREPARED).getOrThrow()
        assertEquals(RefillDecision.PREPARED, snapshot.state.decision)
        assertEquals(false, snapshot.settings?.enabled)
        assertNull(scheduler().update(settings, board).getOrThrow().state.scheduled)
        current = current!!.copy(board = board.copy(id = "changed"))
        assertTrue(scheduler().update(settings, board).isFailure)
        assertNull(scheduler().refresh().getOrThrow().state.decision)
    }

    @Test
    fun defaultsOffAndRebuildsSameAlarmAfterRestart() {
        assertEquals(RefillSnapshot(), scheduler().refresh().getOrThrow())
        assertNull(platform.pending)
        assertEquals(0, platform.cancellations)
        val snapshot = scheduler().update(settings).getOrThrow()
        val scheduled = requireNotNull(platform.pending)
        assertEquals(start.plusSeconds(60), scheduled.at)
        platform.pending = null
        repeat(2) {
            assertEquals(snapshot, scheduler().refresh().getOrThrow())
            assertEquals(scheduled, platform.pending)
        }
        assertFalse(scheduler().deliver(board.id, scheduled.revision).getOrThrow())
        assertEquals(scheduled, platform.pending)
    }

    @Test
    fun deliversOnceAndWithdrawsPostedNotificationAfterBoardCorrection() {
        val first = scheduler().update(settings).getOrThrow()
        clock.advanceSeconds(60)
        assertTrue(scheduler().deliver(board.id, first.state.revision).getOrThrow())
        assertFalse(scheduler().deliver(board.id, first.state.revision).getOrThrow())
        assertEquals(1, platform.posts)
        assertNull(platform.pending)
        assertEquals(first.state.scheduled, scheduler().refresh().getOrThrow().posted)
        assertTrue(platform.visible)
        current = current!!.copy(board = board.copy(startDate = board.startDate.plusDays(1)))
        assertNull(scheduler().refresh().getOrThrow().posted)
        assertFalse(platform.visible)
    }

    @Test
    fun permissionLossBeforeAndDuringDeliveryDoesNotConsumeTheBoard() {
        platform.allowed = false
        val denied = scheduler().update(settings).getOrThrow()
        assertEquals(settings, denied.settings)
        assertNull(denied.state.scheduled)
        assertNull(platform.pending)
        platform.allowed = true
        val enabled = scheduler().refresh().getOrThrow()
        clock.advanceSeconds(60)
        platform.revokeOnPost = true
        assertFalse(scheduler().deliver(board.id, enabled.state.revision).getOrThrow())
        assertFalse(scheduler().read().getOrThrow().state.delivered)
        assertNull(platform.pending)
        assertFalse(platform.visible)
        assertEquals(0, platform.posts)
    }

    @Test
    fun rechecksNextBoardEndAndReplacementAtDeliveryEvenWithoutARefresh() {
        val original = requireNotNull(current)
        val changes = listOf(
            original.copy(nextBoardConfirmed = true),
            original.copy(planEnded = true),
            original.copy(board = null),
            original.copy(board = board.copy(id = "replacement")),
            original.copy(board = board.copy(startDate = board.startDate.plusDays(1))),
        )
        clock.advanceSeconds(60)
        for (change in changes) {
            current = original
            val previous = scheduler().update(settings).getOrThrow()
            assertEquals(board.id, platform.pending?.boardId)
            current = change
            assertFalse(scheduler().deliver(board.id, previous.state.revision).getOrThrow())
            assertNotEquals(previous.state.revision, scheduler().read().getOrThrow().state.revision)
            assertEquals(0, platform.posts)
        }
    }

    @Test
    fun decisionsAreBoardLocalAndSurviveReload() {
        for (choice in RefillDecision.entries) {
            scheduler().clear().getOrThrow()
            val active = scheduler().update(settings).getOrThrow()
            val decided = scheduler().decide(board.id, active.state.revision, choice).getOrThrow()
            assertEquals(choice, scheduler().refresh().getOrThrow().state.decision)
            assertNull(platform.pending)
            assertTrue(scheduler().decide(board.id, active.state.revision, choice).isFailure)
            assertEquals(decided, scheduler().read().getOrThrow())
            current = current!!.copy(board = board.copy(id = "next"))
            assertNull(scheduler().refresh().getOrThrow().state.decision)
            assertEquals("next", platform.pending?.boardId)
            current = current!!.copy(board = board)
        }
    }

    @Test
    fun disableAndClearRejectStaleBroadcastsAndLeaveOtherFilesIntact() {
        val daily = files.newFile("daily")
        val first = scheduler().update(settings).getOrThrow()
        val disabled = scheduler().update(settings.copy(enabled = false)).getOrThrow()
        assertEquals(settings.time, disabled.settings?.time)
        assertNull(platform.pending)
        val second = scheduler().update(settings).getOrThrow()
        assertNotEquals(first.state.revision, second.state.revision)
        clock.advanceSeconds(60)
        assertFalse(scheduler().deliver(board.id, first.state.revision).getOrThrow())
        assertTrue(scheduler().deliver(board.id, second.state.revision).getOrThrow())
        repeat(2) { scheduler().clear().getOrThrow() }
        assertFalse(platform.visible)
        assertTrue(daily.exists())
        assertEquals(RefillSnapshot(), scheduler().read().getOrThrow())
        assertFalse(scheduler().deliver(board.id, second.state.revision).getOrThrow())
    }

    @Test
    fun interruptedSchedulingAndUnavailableStorageCanBeRetried() {
        platform.failSchedule = true
        assertTrue(scheduler().update(settings).isFailure)
        val saved = scheduler().read().getOrThrow()
        val loaded = current
        current = null
        assertTrue(scheduler().refresh().isFailure)
        assertEquals(saved, scheduler().read().getOrThrow())
        current = loaded
        platform.failSchedule = false
        assertEquals(saved, scheduler().refresh().getOrThrow())
        assertEquals(saved.state.revision, platform.pending?.revision)
    }

    @Test
    fun corruptFileCannotTriggerANotificationAndCanStillBeCleared() {
        val saved = scheduler().update(settings).getOrThrow()
        files.root.resolve("pillbox_refill").writeBytes(byteArrayOf(0, 0))
        clock.advanceSeconds(60)
        assertTrue(scheduler().deliver(board.id, saved.state.revision).isFailure)
        assertEquals(0, platform.posts)
        scheduler().clear().getOrThrow()
        assertNull(platform.pending)
        assertNull(scheduler().read().getOrThrow().settings)
    }

    private class FakePlatform : RefillPlatform {
        data class Alarm(val boardId: String, val revision: Long, val at: Instant)
        var pending: Alarm? = null
        var visible = false
        var cancellations = 0
        var posts = 0
        var allowed = true
        var revokeOnPost = false
        var failSchedule = false

        override fun canNotify() = allowed
        override fun schedule(boardId: String, revision: Long, triggerAt: Instant) {
            check(!failSchedule)
            pending = Alarm(boardId, revision, triggerAt)
        }

        override fun cancelAlarm() {
            cancellations++
            pending = null
        }

        override fun post(): Boolean {
            if (revokeOnPost) allowed = false
            if (!allowed) return false
            posts++
            visible = true
            return true
        }

        override fun cancelNotification() {
            cancellations++
            visible = false
        }
    }
}
