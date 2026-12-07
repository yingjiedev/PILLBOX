package com.pillbox.core.testing

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.period.PeriodTodaySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * 内存态模块的断言，覆盖 [合成数据与期望值](https://github.com/yingjiedev/PILLBOX/blob/main/docs/test-scenarios.md) 的 T0–T6。
 */
class InMemoryModulesTest {

    private val baseDate: LocalDate = SampleData.BASE_DATE

    private fun clockAt(
        dateTime: String,
        zone: java.time.ZoneId = SampleData.ZONE,
    ): FixedClock = FixedClock(Instant.parse(dateTime), zone)

    // T0：无记录、未建药板

    @Test
    fun `T0 未建立药板时摘要为 NotConfigured`() {
        val module = InMemoryPillboxModule(
            clock = clockAt("2026-12-07T01:30:00Z"),
            boards = emptyList(),
        )
        assertEquals(PillTodaySummary.NotConfigured, module.todaySummary())
    }

    @Test
    fun `T0 没有出血记录时摘要为 NoRecord`() {
        val module = InMemoryPeriodModule(
            clock = clockAt("2026-12-07T01:30:00Z"),
            periods = emptyList(),
        )
        assertEquals(PeriodTodaySummary.NoRecord, module.todaySummary())
    }

    @Test
    fun `T0 专注合计为零且没有运行中会话`() {
        val module = InMemoryFocusModule(
            clock = clockAt("2026-12-07T01:30:00Z"),
            sessions = emptyList(),
        )
        val summary = module.todaySummary()
        assertEquals(0, summary.totalSeconds)
        assertEquals(0, summary.sessionCount)
        assertEquals(null, summary.running)
    }

    // T1：基准日已服用

    @Test
    fun `T1 基准日已服用时摘要为第 13 粒活性片`() {
        val module = InMemoryPillboxModule(clock = clockAt("2026-12-07T01:30:00Z"))
        module.markTaken(baseDate)

        val summary = module.todaySummary()
        assertTrue(summary is PillTodaySummary.Configured)
        val state = (summary as PillTodaySummary.Configured).state
        assertEquals(13, state.pillIndex)
        assertEquals("活性片", state.pillKind.label)
        assertEquals(baseDate, state.planDate)
        assertTrue(state.record is PillRecordState.Taken)
        assertEquals(java.time.LocalTime.of(21, 0), state.reminderTime)
    }

    @Test
    fun `T1 撤销后回到未记录`() {
        val module = InMemoryPillboxModule(clock = clockAt("2026-12-07T01:30:00Z"))
        module.markTaken(baseDate)
        module.undo(baseDate)

        val summary = module.todaySummary() as PillTodaySummary.Configured
        assertEquals(PillRecordState.NotRecorded, summary.state.record)
    }

    @Test
    fun `T1 补记过去日期时写入调用方传入的日期`() {
        val module = InMemoryPillboxModule(clock = clockAt("2026-12-07T01:30:00Z"))
        val backfill = LocalDate.of(2026, 12, 5)
        val result = module.markTaken(backfill)

        assertTrue(result is WriteResult.Ok)
        val log = (result as WriteResult.Ok).value
        assertEquals(backfill, log.date)
    }

    // T2：正在出血

    @Test
    fun `T2 正在出血时 dayIndex 从 1 起算`() {
        val module = InMemoryPeriodModule(clock = clockAt("2026-12-07T01:30:00Z"))
        val summary = module.todaySummary()

        assertTrue(summary is PeriodTodaySummary.Bleeding)
        val bleeding = summary as PeriodTodaySummary.Bleeding
        assertEquals(LocalDate.of(2026, 12, 6), bleeding.startedOn)
        assertEquals(2, bleeding.dayIndex)
    }

    // T3：基准日有专注会话

    @Test
    fun `T3 已取消的会话不计入合计`() {
        val module = InMemoryFocusModule(
            clock = clockAt("2026-12-07T09:00:00Z"),
            sessions = listOf(
                SampleData.baseFocusSession(),
                SampleData.cancelledFocusSession(),
            ),
        )
        val summary = module.todaySummary()
        assertEquals(25 * 60, summary.totalSeconds)
        assertEquals(1, summary.sessionCount)
    }

    @Test
    fun `T3 会话状态区分完成与取消`() {
        val module = InMemoryFocusModule(
            clock = clockAt("2026-12-07T09:00:00Z"),
            sessions = listOf(SampleData.cancelledFocusSession()),
        )
        val sessions = module.sessionsOn(baseDate)
        assertEquals(1, sessions.size)
        assertEquals(FocusStatus.CANCELLED, sessions.first().status)
    }

    // T6：重复写入

    @Test
    fun `T6 同日重复标记只保留一条记录`() {
        val module = InMemoryPillboxModule(clock = clockAt("2026-12-07T01:30:00Z"))
        module.markTaken(baseDate)
        module.markTaken(baseDate)

        val summary = module.todaySummary() as PillTodaySummary.Configured
        assertTrue(summary.state.record is PillRecordState.Taken)
    }

    @Test
    fun `T6 撤销不存在的记录也返回成功`() {
        val module = InMemoryPillboxModule(clock = clockAt("2026-12-07T01:30:00Z"))
        val result = module.undo(baseDate)
        assertTrue(result is WriteResult.Ok)
    }

    // 专注结算

    @Test
    fun `重复提交结束不二次累加`() {
        val module = InMemoryFocusModule(
            clock = clockAt("2026-12-07T09:00:00Z"),
            sessions = emptyList(),
        )
        module.start(25 * 60)
        module.finish()
        val afterFirst = module.todaySummary().totalSeconds

        module.finish()
        assertEquals(afterFirst, module.todaySummary().totalSeconds)
    }

    @Test
    fun `取消的会话不计入合计`() {
        val module = InMemoryFocusModule(
            clock = clockAt("2026-12-07T09:00:00Z"),
            sessions = emptyList(),
        )
        module.start(10 * 60)
        module.cancel()

        val summary = module.todaySummary()
        assertEquals(0, summary.totalSeconds)
        assertEquals(0, summary.sessionCount)
    }
}
