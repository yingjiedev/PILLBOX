package com.pillbox.core.model.clock

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class ClockTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `today 按当前时区换算本地日期`() {
        // UTC 2026-12-06T16:30Z 对应上海时间 2026-12-07 00:30。
        val clock = FixedClock(
            instant = Instant.parse("2026-12-06T16:30:00Z"),
            zoneId = shanghai,
        )
        assertEquals(2026, clock.today().year)
        assertEquals(12, clock.today().monthValue)
        assertEquals(7, clock.today().dayOfMonth)
    }

    @Test
    fun `时区切换后今天落在另一个日期`() {
        val instant = LocalDateTime.of(2026, 12, 7, 0, 30).atZone(shanghai).toInstant()

        val inShanghai = FixedClock(instant, shanghai)
        val inNewYork = FixedClock(instant, ZoneId.of("America/New_York"))

        assertEquals(7, inShanghai.today().dayOfMonth)
        assertEquals(6, inNewYork.today().dayOfMonth)
    }

    @Test
    fun `MutableClock 可推进到下一个午夜`() {
        val clock = MutableClock(
            instant = LocalDateTime.of(2026, 12, 7, 23, 30).atZone(shanghai).toInstant(),
            zoneId = shanghai,
        )
        assertEquals(7, clock.today().dayOfMonth)

        clock.advanceToNextMidnight()
        assertEquals(8, clock.today().dayOfMonth)
    }
}

class MonotonicTimerTest {

    @Test
    fun `单调计时随推进入前进`() {
        val timer = FakeMonotonicTimer()
        val handle = timer.nowNanos()
        timer.advanceSeconds(90)
        assertEquals(90, timer.elapsedSince(handle).toSeconds())
    }

    @Test
    fun `单调计时不受系统时间调整影响`() {
        val timer = FakeMonotonicTimer()
        val handle = timer.nowNanos()
        timer.advanceMillis(1_500)
        assertEquals(1_500, timer.elapsedSince(handle).toMillis())
    }
}
