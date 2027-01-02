package com.pillbox.core.model.reminder

import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.PillboxStore
import com.pillbox.core.model.store.StorageState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnoozeRulesTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val date = LocalDate.of(2026, 12, 31)
    private val time = LocalTime.of(23, 55)
    private val start = date.atTime(time).atZone(zone).toInstant()
    private val clock = MutableClock(start, zone)
    private val board = PillBoard("first", date.minusDays(27), createdAt = start)
    private val records = PillboxRecords(
        boards = listOf(board),
        currentBoardId = board.id,
        reminderSettings = ReminderSettings(true, time),
    )
    private val store = InMemoryPillboxStore(records)
    private val pillbox = PillboxService(clock, store)
    private val rules = SnoozeRules(clock, pillbox)
    private val offer = SnoozeState(
        notification = ReminderNotification(date, board.id),
        dailyTime = time,
        token = "notification-1",
        expiresAt = date.plusDays(1).atStartOfDay(zone).toInstant(),
    )

    @Test
    fun `仅支持三种间隔且从点击时点开始计时`() {
        clock.advanceSeconds(42)
        for (minutes in listOf(10, 30, 60)) {
            val accepted = requireNotNull(rules.request(offer, offer.token, minutes, true))
            assertEquals(start.plusSeconds(42 + minutes * 60L), accepted.triggerAt)
            assertEquals(SnoozeStatus.PENDING, rules.status(accepted, true))
        }
        for (minutes in listOf(-1, 0, 15, 61, Int.MAX_VALUE)) {
            assertNull(rules.request(offer, offer.token, minutes, true))
        }
        assertEquals(records, store.records.value)
    }

    @Test
    fun `无正式按钮或重复点击不产生第二个排期`() {
        assertNull(rules.request(null, offer.token, 10, true))
        assertNull(rules.request(offer, "superseded", 10, true))
        val pending = requireNotNull(rules.request(offer, offer.token, 10, true))
        clock.advanceSeconds(5)
        assertNull(rules.request(pending, offer.token, 10, true))
        assertNull(rules.request(pending, offer.token, 60, true))
        assertEquals(start.plusSeconds(600), pending.triggerAt)
        val fresh = offer.copy(token = "notification-2")
        assertNull(rules.request(fresh, offer.token, 10, true))
    }

    @Test
    fun `按钮到期后不能重放但跨年跨板的原延后仍能响且不占次日排期`() {
        val tomorrow = date.plusDays(1)
        assertTrue(pillbox.startNextBoard(board.id, tomorrow) is WriteResult.Ok)
        val pending = requireNotNull(rules.request(offer, offer.token, 10, true))
        clock.advanceToNextMidnight()
        assertEquals(SnoozeStatus.CANCEL, rules.status(offer, true))
        assertNull(rules.request(offer, offer.token, 10, true))
        assertEquals(SnoozeStatus.PENDING, rules.status(pending, true))
        clock.advanceSeconds(300)
        assertEquals(SnoozeStatus.DUE, rules.status(pending, true))
        assertEquals(ReminderNotification(date, board.id), pending.notification)
        val daily = requireNotNull(pillbox.reminderPlan(date, tomorrow))
        assertEquals(listOf(tomorrow), daily.dates)
        assertEquals(time, daily.time)
        assertTrue(pillbox.recordTaken(date, start.atZone(zone).toOffsetDateTime()) is WriteResult.Ok)
        assertEquals(SnoozeStatus.CANCEL, rules.status(pending, true))
        assertEquals(daily, pillbox.reminderPlan(date, tomorrow))
    }

    @Test
    fun `切换时区重启不重算间隔且能区分补发与过期`() {
        val pending = requireNotNull(rules.request(offer, offer.token, 60, true))
        val otherClock = MutableClock(start.plusSeconds(3599), ZoneId.of("America/New_York"))
        val restored = SnoozeRules(otherClock, PillboxService(otherClock, store))
        assertEquals(SnoozeStatus.PENDING, restored.status(pending, true))
        otherClock.advanceSeconds(15)
        assertEquals(SnoozeStatus.DUE, restored.status(pending, true))
        assertEquals(Instant.parse("2027-01-01T16:00:00Z"), pending.expiresAt)
        val expired = SnoozeRules(MutableClock(pending.expiresAt, ZoneId.of("UTC")), pillbox)
        assertEquals(SnoozeStatus.CANCEL, expired.status(pending, true))
    }

    @Test
    fun `通知撤权或关闭渠道时拒绝新操作并取消旧排期`() {
        assertNull(rules.request(offer, offer.token, 10, false))
        val pending = requireNotNull(rules.request(offer, offer.token, 10, true))
        assertEquals(SnoozeStatus.CANCEL, rules.status(pending, false))
        clock.advanceSeconds(600)
        assertEquals(SnoozeStatus.CANCEL, rules.status(pending, false))
    }

    @Test
    fun `打卡关闭改时间更换归属和清除均使延后失效`() {
        val pending = requireNotNull(rules.request(offer, offer.token, 30, true))
        assertTrue(pillbox.markTaken(date) is WriteResult.Ok)
        assertEquals(SnoozeStatus.CANCEL, rules.status(pending, true))
        assertNull(rules.request(offer, offer.token, 30, true))
        store.save(records)
        pillbox.updateReminder(false, null)
        assertEquals(SnoozeStatus.CANCEL, rules.status(pending, true))
        pillbox.updateReminder(true, time.minusMinutes(1))
        assertEquals(SnoozeStatus.CANCEL, rules.status(pending, true))
        val other = board.copy(id = "replacement")
        store.save(records.copy(boards = listOf(other), currentBoardId = other.id))
        assertEquals(SnoozeStatus.CANCEL, rules.status(pending, true))
        store.clear()
        assertEquals(SnoozeStatus.CANCEL, rules.status(pending, true))
    }

    @Test
    fun `存储未恢复时不把空快照误判为取消`() {
        val pending = requireNotNull(rules.request(offer, offer.token, 30, true))
        val loading = object : PillboxStore by store {
            override val storageState = MutableStateFlow(StorageState.LOADING)
        }
        val restored = SnoozeRules(clock, PillboxService(clock, loading))
        for (progress in listOf(StorageState.LOADING, StorageState.LOAD_FAILED, StorageState.PENDING)) {
            loading.storageState.value = progress
            assertEquals(SnoozeStatus.RETRY, restored.status(pending, true))
            assertNull(restored.request(offer, offer.token, 30, true))
        }
        loading.storageState.value = StorageState.SAVED
        assertEquals(SnoozeStatus.PENDING, restored.status(pending, true))
    }
}
