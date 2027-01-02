package com.pillbox.app.reminder

import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.reminder.ReminderNotification
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.reminder.SnoozeRules
import com.pillbox.core.model.reminder.SnoozeState
import com.pillbox.core.model.reminder.SnoozeStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SnoozeStoreTest {
    @get:Rule val files = TemporaryFolder()
    private val now = Instant.parse("2028-02-29T15:55:00.123456Z")
    private val clock = MutableClock(now, ZoneId.of("Asia/Shanghai"))
    private val today = clock.today()
    private val tomorrow = today.plusDays(1)
    private val time = LocalTime.of(23, 55)
    private val board = PillBoard("test-board", today, createdAt = now)
    private val pillbox = PillboxService(
        clock,
        InMemoryPillboxStore(
            PillboxRecords(listOf(board), board.id, reminderSettings = ReminderSettings(true, time)),
        ),
    )
    private val offer = SnoozeState(
        ReminderNotification(today, board.id),
        time,
        "test-token",
        tomorrow.atStartOfDay(clock.zone()).toInstant(),
    )

    private fun store() = SnoozeStore(files.root, SnoozeRules(clock, pillbox))

    private fun accept(date: LocalDate = today, token: String = offer.token): SnoozeState {
        val state = offer.copy(
            notification = ReminderNotification(date, board.id),
            token = token,
            expiresAt = date.plusDays(1).atStartOfDay(clock.zone()).toInstant(),
        )
        assertTrue(store().offer(state, true))
        return requireNotNull(store().request(date, token, 30, true))
    }

    @Test
    fun `旧按钮和重复点击不能覆盖首次选择`() {
        val first = store()
        val second = store()
        assertTrue(first.offer(offer, true))
        assertTrue(second.offer(offer.copy(token = "new"), true))
        assertNull(first.request(today, offer.token, 10, true))
        val pending = requireNotNull(second.request(today, "new", 60, true))
        assertFalse(first.offer(offer, true))
        assertNull(first.request(today, "new", 10, true))
        assertEquals(mapOf(pending to SnoozeStatus.PENDING), store().reconcile(true) { error("不应取消") })
    }

    @Test
    fun `调度失败保留原按钮且重试只提交一次闹钟`() {
        val current = store()
        assertTrue(current.offer(offer, true))
        assertTrue(current.available(today, offer.token, true))
        assertFalse(current.available(today, offer.token, false))
        assertFalse(current.available(today, "old", true))
        assertThrows(IllegalStateException::class.java) {
            current.request(today, offer.token, 30, true) { error("模拟系统拒绝排期") }
        }
        assertTrue(store().available(today, offer.token, true))
        val triggers = mutableListOf<Instant?>()
        repeat(2) {
            store().request(today, offer.token, 30, true) { triggers.add(it.triggerAt) }
        }
        assertEquals(listOf(now.plusSeconds(1800)), triggers)
        assertFalse(current.available(today, offer.token, true))
    }

    @Test
    fun `延后通知换发令牌后仍归原计划日并拒绝上一次按钮和广播`() {
        accept()
        clock.advanceSeconds(1800)
        val fresh = "new-token"
        assertTrue(store().deliver(today, offer.token, true, fresh) {
            assertEquals(today, it.localDate)
            true
        })
        assertTrue(store().available(today, fresh, true))
        assertFalse(store().available(tomorrow, fresh, true))
        assertNull(store().request(today, offer.token, 10, true))
        val second = requireNotNull(store().request(today, fresh, 10, true))
        assertEquals(now.plusSeconds(2400), second.triggerAt)
        clock.advanceSeconds(600)
        assertFalse(store().deliver(today, offer.token, true) { error("旧闹钟") })
        assertTrue(store().deliver(today, fresh, true) { true })
    }

    @Test
    fun `到点再次检查打卡和通知权限并清理对应闹钟`() {
        accept()
        clock.advanceSeconds(1800)
        assertFalse(store().deliver(today, offer.token, false) { error("已撤权") })
        pillbox.recordTaken(today, now.atZone(clock.zone()).toOffsetDateTime())
        assertFalse(store().deliver(today, offer.token, true) { error("已记录") })
        val cancelled = mutableListOf<LocalDate>()
        assertTrue(store().reconcile(true) { cancelled.add(it) }.isEmpty())
        assertEquals(listOf(today), cancelled)
        pillbox.undo(today)
        assertFalse(store().deliver(today, offer.token, true) { error("撤销打卡后不重放旧闹钟") })
    }

    @Test
    fun `跨午夜重启保留触发时点和原计划日且失败重试只消费一次`() {
        val pending = accept()
        clock.advanceToNextMidnight()
        val restored = store()
        assertEquals(now.plusSeconds(1800), pending.triggerAt)
        assertEquals(mapOf(pending to SnoozeStatus.PENDING), restored.reconcile(true) { error("不应取消") })
        assertFalse(restored.deliver(today, offer.token, true) { error("尚未到点") })
        clock.advanceSeconds(1600)
        assertEquals(mapOf(pending to SnoozeStatus.DUE), store().reconcile(true) { error("不应取消") })
        assertFalse(restored.deliver(today, "stale", true) { error("过期广播") })
        assertFalse(restored.deliver(today, offer.token, true) { false })
        assertTrue(store().deliver(today, offer.token, true) {
            assertEquals(offer.notification, it)
            true
        })
        assertFalse(restored.deliver(today, offer.token, true) { error("重复投递") })
    }

    @Test
    fun `原计划日分别存储并独立取消`() {
        accept()
        clock.advanceToNextMidnight()
        val next = accept(tomorrow, "second")
        pillbox.recordTaken(today, now.atZone(clock.zone()).toOffsetDateTime())
        val cancelled = mutableListOf<LocalDate>()
        assertEquals(mapOf(next to SnoozeStatus.PENDING), store().reconcile(true) { cancelled.add(it) })
        assertEquals(listOf(today), cancelled)
        assertTrue(store().reconcile(false) { cancelled.add(it) }.isEmpty())
        assertEquals(listOf(today, tomorrow), cancelled)
        assertTrue(store().reconcile(true) { error("不应重复取消") }.isEmpty())
    }

    @Test
    fun `过期按钮和迟到多日的广播不能创建通知`() {
        assertTrue(store().offer(offer, true))
        clock.advanceToNextMidnight()
        assertNull(store().request(today, offer.token, 10, true))
        accept(tomorrow, "new")
        clock.advanceToNextMidnight()
        assertFalse(store().deliver(tomorrow, "new", true) { error("过期广播") })
        val cancelled = mutableSetOf<LocalDate>()
        assertTrue(store().reconcile(true) { cancelled.add(it) }.isEmpty())
        assertEquals(setOf(today, tomorrow), cancelled)
    }

    @Test
    fun `清除中断后仍能按原计划日重试且不碰其他文件`() {
        val other = files.newFile("other")
        accept()
        assertThrows(IllegalStateException::class.java) {
            store().clear { error("模拟系统取消失败") }
        }
        val cancelled = mutableListOf<LocalDate>()
        store().clear { cancelled.add(it) }
        store().clear { error("不应重复取消") }
        assertEquals(listOf(today), cancelled)
        assertTrue(other.exists())
        assertNull(store().request(today, offer.token, 30, true))
        assertTrue(store().reconcile(true) { error("不应重建") }.isEmpty())
    }

    @Test
    fun `损坏或串日的状态均不投递且不影响其他日期`() {
        val pending = accept()
        val directory = files.root.resolve("pillbox_snoozes")
        directory.resolve(today.toString()).copyTo(directory.resolve(tomorrow.toString()))
        val truncated = today.minusDays(1)
        directory.resolve(truncated.toString()).writeBytes(byteArrayOf(0, 0))
        val cancelled = mutableSetOf<LocalDate>()
        assertEquals(mapOf(pending to SnoozeStatus.PENDING), store().reconcile(true) { cancelled.add(it) })
        assertEquals(setOf(tomorrow, truncated), cancelled)
        assertTrue(directory.resolve(today.toString()).exists())
    }
}
