package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话的更正与删除。
 *
 * 覆盖 Issue #12 的验收条件：修改或删除会话后重算周统计，今日页同步更新。
 */
class FocusSessionEditTest {

    private val zone: ZoneOffset = ZoneOffset.ofHours(8)
    private val today: LocalDate = LocalDate.of(2026, 12, 7)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        LocalDateTime.of(year, month, day, hour, minute).toInstant(zone)

    private fun clock(at: Instant = at(2026, 12, 7, 18, 0)) = MutableClock(at, zone)

    private fun completed(
        id: String,
        date: LocalDate,
        startedAt: Instant,
        activeSeconds: Int,
    ) = FocusSession(
        id = id,
        date = date,
        startedAt = startedAt,
        offsetMinutes = 480,
        endedAt = startedAt.plusSeconds(activeSeconds.toLong()),
        activeSeconds = activeSeconds,
        status = FocusStatus.COMPLETED,
    )

    @Test
    fun `更正时长后今日与本周合计同步重算`() {
        val session = completed("f_1", today, at(2026, 12, 7, 9, 0), 25 * 60)
        val service = FocusService(clock(), FakeFocusStore(listOf(session)), FakeMonotonicTimer())

        assertEquals(25 * 60, service.todaySummary().totalSeconds)
        assertEquals(25 * 60, service.weekSummary(today).totalSeconds)

        val result = service.updateSession(
            FocusSessionEdit(id = "f_1", date = today, activeSeconds = 40 * 60),
        )

        assertTrue(result is WriteResult.Ok)
        assertEquals(40 * 60, (result as WriteResult.Ok).value.activeSeconds)
        // 今日合计与本周合计都跟着重算。
        assertEquals(40 * 60, service.todaySummary().totalSeconds)
        assertEquals(40 * 60, service.weekSummary(today).totalSeconds)
        assertEquals(1, service.weekSummary(today).sessionCount)
    }

    @Test
    fun `更正归属日后会话移到新的日期`() {
        // 时钟落在周四，同周内还有更早的日期可以改到。
        val thursday = LocalDate.of(2026, 12, 10)
        val session = completed("f_1", thursday, at(2026, 12, 10, 9, 0), 25 * 60)
        val service = FocusService(
            clock(at(2026, 12, 10, 18, 0)),
            FakeFocusStore(listOf(session)),
            FakeMonotonicTimer(),
        )

        // 改到同一周的周二（12-08）。
        val result = service.updateSession(
            FocusSessionEdit(id = "f_1", date = LocalDate.of(2026, 12, 8), activeSeconds = 25 * 60),
        )

        assertTrue(result is WriteResult.Ok)
        val updated = (result as WriteResult.Ok).value
        assertEquals(LocalDate.of(2026, 12, 8), updated.date)
        // 开始钟点保持不变：09:00 仍是 09:00。
        assertEquals(at(2026, 12, 8, 9, 0), updated.startedAt)
        // 今日合计清零，本周合计不变（同一周内换日）。
        assertEquals(0, service.todaySummary().totalSeconds)
        assertEquals(25 * 60, service.weekSummary(thursday).totalSeconds)
        assertEquals(25 * 60, service.weekSummary(LocalDate.of(2026, 12, 8)).totalSeconds)
    }

    @Test
    fun `更正归属日跨周时周统计按新的一周归属`() {
        // 时钟落在 12-20，让下一周（12-14 起）成为已经过去的日期。
        val session = completed("f_1", today, at(2026, 12, 7, 9, 0), 25 * 60)
        val service = FocusService(
            clock(at(2026, 12, 20, 9, 0)),
            FakeFocusStore(listOf(session)),
            FakeMonotonicTimer(),
        )

        // 移到下一周（12-14 是周一）。
        service.updateSession(
            FocusSessionEdit(id = "f_1", date = LocalDate.of(2026, 12, 14), activeSeconds = 25 * 60),
        )

        // 原周不再包含它，新的一周包含它。
        assertEquals(0, service.weekSummary(today).totalSeconds)
        assertEquals(0, service.weekSummary(today).sessionCount)
        assertEquals(25 * 60, service.weekSummary(LocalDate.of(2026, 12, 14)).totalSeconds)
        assertEquals(1, service.weekSummary(LocalDate.of(2026, 12, 14)).sessionCount)
    }

    @Test
    fun `更正不存在的会话返回可读错误`() {
        val service = FocusService(clock(), FakeFocusStore(), FakeMonotonicTimer())

        val result = service.updateSession(
            FocusSessionEdit(id = "f_none", date = today, activeSeconds = 60),
        )

        assertTrue(result is WriteResult.Error)
        assertEquals(Reason.SESSION_NOT_FOUND, (result as WriteResult.Error).reason)
    }

    @Test
    fun `运行中与已取消的会话不能更正`() {
        val running = FocusSession(
            id = "f_run",
            date = today,
            startedAt = at(2026, 12, 7, 17, 0),
            offsetMinutes = 480,
            activeSeconds = 60,
            status = FocusStatus.RUNNING,
        )
        val cancelled = completed("f_cancel", today, at(2026, 12, 7, 9, 0), 10 * 60)
            .copy(status = FocusStatus.CANCELLED)
        val service = FocusService(
            clock(),
            FakeFocusStore(listOf(running, cancelled)),
            FakeMonotonicTimer(),
        )

        val runResult = service.updateSession(
            FocusSessionEdit(id = "f_run", date = today, activeSeconds = 60),
        )
        assertTrue(runResult is WriteResult.Error)
        assertEquals(Reason.SESSION_RUNNING, (runResult as WriteResult.Error).reason)

        val cancelResult = service.updateSession(
            FocusSessionEdit(id = "f_cancel", date = today, activeSeconds = 60),
        )
        assertTrue(cancelResult is WriteResult.Error)
        assertEquals(Reason.SESSION_NOT_EDITABLE, (cancelResult as WriteResult.Error).reason)
    }

    @Test
    fun `归属日不能晚于今天`() {
        val session = completed("f_1", today, at(2026, 12, 7, 9, 0), 25 * 60)
        val service = FocusService(clock(), FakeFocusStore(listOf(session)), FakeMonotonicTimer())

        val result = service.updateSession(
            FocusSessionEdit(id = "f_1", date = today.plusDays(1), activeSeconds = 25 * 60),
        )

        assertTrue(result is WriteResult.Error)
        assertEquals(Reason.FUTURE_SESSION, (result as WriteResult.Error).reason)
    }

    @Test
    fun `删除会话后今日与本周合计重算`() {
        val first = completed("f_1", today, at(2026, 12, 7, 9, 0), 25 * 60)
        val second = completed("f_2", today, at(2026, 12, 7, 14, 0), 15 * 60)
        val service = FocusService(
            clock(),
            FakeFocusStore(listOf(first, second)),
            FakeMonotonicTimer(),
        )

        assertEquals(40 * 60, service.todaySummary().totalSeconds)
        assertEquals(40 * 60, service.weekSummary(today).totalSeconds)

        val result = service.deleteSession("f_1")

        assertTrue(result is WriteResult.Ok)
        assertEquals(15 * 60, service.todaySummary().totalSeconds)
        assertEquals(1, service.todaySummary().sessionCount)
        assertEquals(15 * 60, service.weekSummary(today).totalSeconds)
        assertEquals(1, service.weekSummary(today).sessionCount)
        assertTrue(service.sessionsOn(today).none { it.id == "f_1" })
    }

    @Test
    fun `删除不存在的会话幂等成功`() {
        val service = FocusService(clock(), FakeFocusStore(), FakeMonotonicTimer())

        assertTrue(service.deleteSession("f_none") is WriteResult.Ok)
        assertTrue(service.deleteSession("f_none") is WriteResult.Ok)
    }

    @Test
    fun `运行中的会话不能删除`() {
        val timer = FakeMonotonicTimer()
        val service = FocusService(clock(), FakeFocusStore(), timer)
        service.start(25 * 60)
        val runningId = service.todaySummary().running?.id

        val result = service.deleteSession(requireNotNull(runningId))

        assertTrue(result is WriteResult.Error)
        assertEquals(Reason.SESSION_RUNNING, (result as WriteResult.Error).reason)
        // 运行态不受影响。
        assertEquals(requireNotNull(runningId), service.todaySummary().running?.id)
    }

    @Test
    fun `历史日期列表按日期倒序`() {
        val sessions = listOf(
            completed("f_1", LocalDate.of(2026, 12, 1), at(2026, 12, 1, 9, 0), 60),
            completed("f_2", LocalDate.of(2026, 12, 5), at(2026, 12, 5, 9, 0), 60),
            completed("f_3", LocalDate.of(2026, 12, 5), at(2026, 12, 5, 14, 0), 60),
        )
        val service = FocusService(clock(), FakeFocusStore(sessions), FakeMonotonicTimer())

        assertEquals(
            listOf(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 1)),
            service.sessionDates(),
        )
        // 区间内是三条会话（12-05 那天有两段）。
        assertEquals(3, service.sessionsIn(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5)).size)
    }

    @Test
    fun `清除数据后周统计回到无记录`() {
        val session = completed("f_1", today, at(2026, 12, 7, 9, 0), 25 * 60)
        val service = FocusService(clock(), FakeFocusStore(listOf(session)), FakeMonotonicTimer())

        service.onDataCleared()

        assertEquals(0, service.weekSummary(today).totalSeconds)
        assertEquals(0, service.weekSummary(today).sessionCount)
        assertTrue(service.weekSummary(today).isEmpty)
        assertTrue(service.sessionDates().isEmpty())
    }

    @Test
    fun `删除后重复结束不返回已删除的会话`() {
        val timer = FakeMonotonicTimer()
        val service = FocusService(clock(), FakeFocusStore(), timer)
        service.start(25 * 60)
        timer.advanceSeconds(600)
        val settled = (service.finish() as WriteResult.Ok).value

        service.deleteSession(settled.id)

        // 已删除后再次结束既不返回旧会话，也不报错说还有运行中会话。
        val again = service.finish()
        assertTrue(again is WriteResult.Error)
        assertEquals(Reason.NO_RUNNING_SESSION, (again as WriteResult.Error).reason)
        assertNull(service.todaySummary().running)
    }
}
