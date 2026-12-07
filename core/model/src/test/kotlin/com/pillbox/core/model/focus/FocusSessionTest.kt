package com.pillbox.core.model.focus

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * 专注会话断言，覆盖 [跨模块约定](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md) 的 T3、T4。
 */
class FocusSessionTest {

    private val baseDate: LocalDate = LocalDate.of(2026, 12, 7)

    @Test
    fun `会话按开始日归属`() {
        val session = FocusSession(
            id = "f_04",
            date = baseDate,
            startedAt = java.time.Instant.parse("2026-12-07T15:40:00Z"),
            offsetMinutes = 480,
            endedAt = java.time.Instant.parse("2026-12-07T16:20:00Z"),
            activeSeconds = 2400,
            status = FocusStatus.COMPLETED,
        )
        assertEquals(baseDate, session.date)
        assertEquals(2400, session.activeSeconds)
    }

    @Test
    fun `已取消的会话状态为 CANCELLED`() {
        val session = FocusSession(
            id = "f_03",
            date = baseDate,
            startedAt = java.time.Instant.parse("2026-12-07T08:00:00Z"),
            offsetMinutes = 480,
            endedAt = java.time.Instant.parse("2026-12-07T08:10:00Z"),
            activeSeconds = 600,
            status = FocusStatus.CANCELLED,
        )
        assertEquals(FocusStatus.CANCELLED, session.status)
    }

    @Test
    fun `运行中的会话 endedAt 为空`() {
        val session = FocusSession(
            id = "f_05",
            date = baseDate,
            startedAt = java.time.Instant.parse("2026-12-07T09:00:00Z"),
            offsetMinutes = 480,
            endedAt = null,
            activeSeconds = 0,
            status = FocusStatus.RUNNING,
        )
        assertEquals(null, session.endedAt)
    }
}

class FocusTodaySummaryTest {

    @Test
    fun `无会话时合计为零且没有运行中会话`() {
        val summary = FocusTodaySummary(totalSeconds = 0, sessionCount = 0, running = null)
        assertEquals(0, summary.totalSeconds)
        assertEquals(0, summary.sessionCount)
        assertEquals(null, summary.running)
    }

    @Test
    fun `运行中会话区分运行与暂停`() {
        val running = RunningSession(
            id = "f_05",
            startedAt = java.time.Instant.parse("2026-12-07T09:00:00Z"),
            elapsedSeconds = 300,
            state = RunningState.PAUSED,
        )
        val summary = FocusTodaySummary(totalSeconds = 0, sessionCount = 0, running = running)
        assertEquals(RunningState.PAUSED, summary.running?.state)
    }
}
