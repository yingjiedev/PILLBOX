package com.pillbox.core.model.medbox

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.reminder.dailyReminderLabel
import com.pillbox.core.model.today.MedicationOverview
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 药盒的提醒设置与提醒计划。
 *
 * 提醒时间归药盒模块所有：启停、保留时间、已完成日期过滤都在这里断言。
 */
class PillboxReminderSettingsTest {

    private val clock = TestClock()
    private val store = InMemoryPillboxStore()
    private var refreshCount = 0
    private val service = PillboxService(clock, store) { refreshCount++ }

    @Test
    fun `默认没有提醒设置`() {
        assertEquals(ReminderSettings(enabled = false, time = null), service.reminderSettings())
    }

    @Test
    fun `没有时间时开启提醒被拒绝且不写入`() {
        val result = service.updateReminder(enabled = true, time = null)

        assertEquals(WriteResult.Error(Reason.INVALID_REMINDER_TIME), result)
        assertEquals(ReminderSettings(enabled = false, time = null), service.reminderSettings())
        assertEquals(0, refreshCount)
    }

    @Test
    fun `设置时间后可以开启提醒`() {
        service.updateReminder(enabled = false, time = LocalTime.of(21, 0)).value()
        val result = service.updateReminder(enabled = true, time = null).value()

        assertEquals(ReminderSettings(enabled = true, time = LocalTime.of(21, 0)), result)
        assertEquals(result, service.reminderSettings())
    }

    @Test
    fun `关闭提醒保留上次设置的时间`() {
        service.updateReminder(enabled = true, time = LocalTime.of(21, 0)).value()

        val result = service.updateReminder(enabled = false, time = null).value()

        assertEquals(ReminderSettings(enabled = false, time = LocalTime.of(21, 0)), result)
    }

    @Test
    fun `今日摘要区分未设置已关闭和已开启且关闭时没有生效时间`() {
        service.createBoard(clock.today(), 13).value()
        fun summary() = MedicationOverview.of(service.todaySummary(), null) as MedicationOverview.Scheduled
        fun label() = summary().let { dailyReminderLabel(it.savedReminderTime, it.reminderTime != null) }

        assertEquals("设置每日提醒", label())
        val saved = LocalTime.of(21, 0)
        service.updateReminder(true, saved).value()
        assertEquals(saved, summary().reminderTime)
        assertEquals("21:00 · 已开启", label())
        service.updateReminder(false, null).value()
        assertNull(summary().reminderTime)
        assertEquals(saved, summary().savedReminderTime)
        assertEquals("21:00 · 已关闭", label())
        service.updateReminder(false, LocalTime.of(7, 5)).value()
        assertEquals("07:05 · 已关闭", label())
        service.updateReminder(true, null).value()
        assertEquals("07:05 · 已开启", label())
    }

    @Test
    fun `只读药板的摘要不会带入当前药板的提醒时间`() {
        val last = clock.today()
        val board = service.createBoard(last, 28).value()
        service.startNextBoard(board.id, last.plusDays(1)).value()
        service.updateReminder(true, LocalTime.of(21, 0)).value()
        val old = service.summaryOn(last.minusDays(1)) as PillTodaySummary.Configured
        assertNull(old.state.reminderTime)
        assertNull(old.state.savedReminderTime)
    }

    @Test
    fun `重复提交相同设置不会重复写入`() {
        service.updateReminder(enabled = true, time = LocalTime.of(21, 0)).value()
        val writes = refreshCount

        service.updateReminder(enabled = true, time = LocalTime.of(21, 0)).value()

        assertEquals(writes, refreshCount)
    }

    @Test
    fun `修改提醒时间会触发重排`() {
        service.updateReminder(enabled = true, time = LocalTime.of(21, 0)).value()
        val writes = refreshCount

        service.updateReminder(enabled = true, time = LocalTime.of(8, 30)).value()

        assertTrue(refreshCount > writes)
        assertEquals(LocalTime.of(8, 30), service.reminderSettings().time)
    }

    @Test
    fun `未启用提醒时没有提醒计划`() {
        service.createBoard(clock.today(), 13).value()
        service.updateReminder(enabled = true, time = LocalTime.of(21, 0)).value()
        service.updateReminder(enabled = false, time = null).value()

        assertNull(service.reminderPlan(clock.today(), clock.today().plusDays(7)))
    }

    @Test
    fun `没有药板时没有提醒计划`() {
        service.updateReminder(enabled = true, time = LocalTime.of(21, 0)).value()

        assertNull(service.reminderPlan(clock.today(), clock.today().plusDays(7)))
    }

    @Test
    fun `提醒计划跳过已服用的日期与窗口外的日期`() {
        val board = service.createBoard(clock.today(), 13).value()
        service.updateReminder(enabled = true, time = LocalTime.of(21, 0)).value()
        service.markTaken(clock.today()).value()

        val plan = requireNotNull(service.reminderPlan(clock.today(), clock.today().plusDays(3)))

        assertEquals(board.id, plan.boardId)
        assertEquals(LocalTime.of(21, 0), plan.time)
        assertEquals(
            listOf(clock.today().plusDays(1), clock.today().plusDays(2), clock.today().plusDays(3)),
            plan.dates,
        )
    }

    @Test
    fun `撤销记录后该日期重新进入提醒计划`() {
        service.createBoard(clock.today(), 13).value()
        service.updateReminder(enabled = true, time = LocalTime.of(21, 0)).value()
        service.markTaken(clock.today()).value()
        assertTrue(clock.today() !in requireNotNull(service.reminderPlan(clock.today(), clock.today().plusDays(3))).dates)

        service.undo(clock.today()).value()

        assertTrue(clock.today() in requireNotNull(service.reminderPlan(clock.today(), clock.today().plusDays(3))).dates)
    }

    private fun <T> WriteResult<T>.value(): T = (this as WriteResult.Ok).value
}

private class TestClock : Clock {
    var instant: Instant = Instant.parse("2026-12-07T01:30:00Z")
    override fun now(): Instant = instant
    override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
}
