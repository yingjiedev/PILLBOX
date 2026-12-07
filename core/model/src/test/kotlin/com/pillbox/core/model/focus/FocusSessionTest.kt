package com.pillbox.core.model.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * 专注会话的规则断言。
 *
 * 覆盖跨模块约定 §1.5：系统时间被回拨时按 `activeSeconds` 结算，
 * 展示用 `startedAt + activeSeconds` 兜底。
 */
class FocusSessionTest {

    private val baseDate: LocalDate = LocalDate.of(2026, 12, 7)

    private fun session(
        startedAt: String,
        endedAt: String?,
        activeSeconds: Int,
        status: FocusStatus = FocusStatus.COMPLETED,
    ) = FocusSession(
        id = "f_04",
        date = baseDate,
        startedAt = Instant.parse(startedAt),
        offsetMinutes = 480,
        endedAt = endedAt?.let(Instant::parse),
        activeSeconds = activeSeconds,
        status = status,
    )

    @Test
    fun `正常结束时时点保持不变`() {
        val session = session(
            startedAt = "2026-12-07T15:40:00Z",
            endedAt = "2026-12-07T16:20:00Z",
            activeSeconds = 2400,
        )

        assertEquals(Instant.parse("2026-12-07T16:20:00Z"), session.displayEndedAt)
        assertEquals(baseDate, session.date)
    }

    @Test
    fun `系统时间回拨时以 startedAt 加 activeSeconds 兜底`() {
        val session = session(
            startedAt = "2026-12-07T16:00:00Z",
            endedAt = "2026-12-07T15:30:00Z",
            activeSeconds = 2400,
        )

        assertEquals(Instant.parse("2026-12-07T16:40:00Z"), session.displayEndedAt)
    }

    @Test
    fun `运行中会话没有展示用结束点`() {
        val session = session(
            startedAt = "2026-12-07T09:00:00Z",
            endedAt = null,
            activeSeconds = 0,
            status = FocusStatus.RUNNING,
        )

        assertNull(session.displayEndedAt)
    }
}
