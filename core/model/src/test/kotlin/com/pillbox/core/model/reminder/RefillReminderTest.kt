package com.pillbox.core.model.reminder

import com.pillbox.core.model.medbox.PillBoard
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RefillReminderTest {
    private val board = PillBoard("first", LocalDate.of(2028, 2, 5), createdAt = Instant.EPOCH)
    private val settings = RefillSettings(true, 3, LocalTime.of(18, 20))
    private val due = ZonedDateTime.parse("2028-02-29T18:20:00+08:00[Asia/Shanghai]")

    private fun plan(
        source: PillBoard? = board,
        options: RefillSettings = settings,
        state: RefillState = RefillState(),
        now: ZonedDateTime = due.minusDays(1),
        next: Boolean = false,
        ended: Boolean = false,
        allowed: Boolean = true,
    ) = RefillReminder.plan(source, options, state, now, next, ended, allowed)

    @Test
    fun `按计划日算剩余日期含今天且不依赖打卡`() {
        assertEquals(LocalDate.of(2028, 3, 3), plan().endDate)
        assertEquals(28, plan(now = due.minusMonths(1)).remainingDays)
        assertEquals(28, plan(now = due.minusDays(24)).remainingDays)
        assertEquals(4, plan(now = due).remainingDays)
        assertEquals(1, plan(now = due.plusDays(3)).remainingDays)
        assertEquals(0, plan(now = due.plusDays(4)).remainingDays)
        assertEquals(0, plan(source = null).remainingDays)
        assertNull(plan(source = null).endDate)
        assertNull(plan(source = null).state.scheduled)
    }

    @Test
    fun `快捷和自定义天数从结束日倒推并使用明确给定的时间`() {
        assertEquals(listOf(1, 3, 7), RefillSettings.quickDays)
        for (lead in listOf(1, 3, 7, 13, 27)) {
            val options = settings.copy(daysBefore = lead, time = LocalTime.of(6, 45))
            val first = plan(options = options, now = due.minusMonths(1))
            val date = board.endDate.minusDays(lead.toLong())
            assertEquals(date, first.reminderDate)
            assertEquals(date.atTime(6, 45).atZone(due.zone).toInstant(), first.state.scheduled?.triggerAt)
        }
        for (invalid in listOf(-1, 0, 28, Int.MAX_VALUE)) {
            assertThrows(IllegalArgumentException::class.java) { settings.copy(daysBefore = invalid) }
        }
        val short = board.copy(startDate = LocalDate.MIN, pillCount = 3, activeCount = 3)
        assertNull(plan(source = short).reminderDate)
    }

    @Test
    fun `重复刷新与重启不改变版本且成功投递后不再响`() {
        val initial = plan().state
        assertEquals(initial, plan(state = initial.copy()).state)
        val early = plan(state = initial, now = due.minusSeconds(1))
        assertFalse(early.due)
        assertNull(early.afterDelivery(board.id, initial.revision))
        val current = plan(state = initial, now = due.plusSeconds(30))
        assertTrue(current.due)
        assertNull(current.afterDelivery("other", initial.revision))
        assertNull(current.afterDelivery(board.id, initial.revision - 1))
        val consumed = requireNotNull(current.afterDelivery(board.id, initial.revision))
        assertTrue(consumed.delivered)
        val replay = plan(state = consumed, now = due)
        assertNull(replay.state.scheduled)
        assertNull(replay.afterDelivery(board.id, initial.revision))
        assertNull(plan(state = consumed, now = due.minusHours(1)).state.scheduled)
        assertEquals(RefillDecision.PREPARED, replay.decide(board.id, initial.revision, RefillDecision.PREPARED)?.decision)
    }

    @Test
    fun `提醒当天可以延迟投递但错过日期和刚开启时不补旧提醒`() {
        val original = plan().state
        assertTrue(plan(state = original, now = due).due)
        assertNull(plan(state = original, now = due.plusDays(1)).state.scheduled)
        assertNull(plan(now = due.plusSeconds(1)).state.scheduled)
    }

    @Test
    fun `已准备和忽略只作用本板且不被同板更正或设置重排抹去`() {
        val active = plan()
        val revision = active.state.revision
        for (choice in RefillDecision.entries) {
            val decided = requireNotNull(active.decide(board.id, revision, choice))
            assertEquals(choice, decided.decision)
            assertNull(decided.scheduled)
            val changed = plan(board.copy(startDate = board.startDate.plusDays(1)), settings.copy(daysBefore = 1), decided)
            assertEquals(decided, changed.state)
            assertNull(changed.afterDelivery(board.id, revision))
            assertNull(changed.decide(board.id, revision, choice))
            assertEquals(decided, changed.decide(board.id, decided.revision, choice))
            val nextBoard = board.copy(id = "second", startDate = board.endDate.plusDays(1))
            val swapped = plan(nextBoard, state = decided)
            assertNull(swapped.state.decision)
            assertEquals(nextBoard.startDate, swapped.state.scheduled?.startDate)
            assertNull(swapped.decide(board.id, decided.revision, choice))
        }
    }

    @Test
    fun `关闭拒绝授权已确认下一板结束计划清除后均不能重放旧版`() {
        val previous = plan().state
        val cancelled = listOf(
            plan(options = settings.copy(enabled = false), state = previous),
            plan(state = previous, allowed = false),
            plan(state = previous, next = true),
            plan(state = previous, ended = true),
            plan(source = null, state = previous),
        )
        for (current in cancelled) {
            assertNull(current.state.scheduled)
            assertNotEquals(previous.revision, current.state.revision)
            assertNull(current.afterDelivery(board.id, previous.revision))
            val restored = plan(state = current.state, now = due)
            assertTrue(restored.due)
            assertNull(restored.afterDelivery(board.id, previous.revision))
        }
    }

    @Test
    fun `日期纠正后即使调整提前天数得到同一触发时刻也不接受旧版本`() {
        val previous = plan().state
        val corrected = board.copy(startDate = board.startDate.plusDays(1))
        val current = plan(corrected, settings.copy(daysBefore = 4), previous, due)
        assertEquals(previous.scheduled?.triggerAt, current.state.scheduled?.triggerAt)
        assertTrue(current.due)
        assertNotEquals(previous.revision, current.state.revision)
        assertNull(current.afterDelivery(board.id, previous.revision))
        val reverted = plan(state = current.state, now = due)
        assertNull(reverted.afterDelivery(board.id, previous.revision))
    }

    @Test
    fun `切换时区按当地时间重排且跨年不使用固定小时数`() {
        val source = board.copy(startDate = LocalDate.of(2027, 12, 6))
        val before = ZonedDateTime.parse("2027-12-28T16:00:00+08:00[Asia/Shanghai]")
        val local = plan(source, now = before)
        assertEquals(LocalDate.of(2028, 1, 2), local.endDate)
        assertEquals(LocalDate.of(2027, 12, 30), local.reminderDate)
        val other = plan(source, state = local.state, now = before.withZoneSameInstant(ZoneId.of("America/New_York")))
        assertEquals(local.reminderDate, other.reminderDate)
        assertNotEquals(local.state.revision, other.state.revision)
        assertEquals(Instant.parse("2027-12-30T23:20:00Z"), other.state.scheduled?.triggerAt)
    }
}
