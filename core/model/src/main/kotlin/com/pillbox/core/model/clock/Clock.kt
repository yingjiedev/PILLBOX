package com.pillbox.core.model.clock

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 时钟端口。
 *
 * 业务代码不直接调用系统时间或系统时区，一律从这里取。
 *
 * @see <a href="https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md">跨模块约定 §3.3</a>
 */
interface Clock {
    /** 当前时点。 */
    fun now(): Instant

    /** 当前所属时区。 */
    fun zone(): ZoneId

    /** 当前本地日历日期，等价于 [now] 在 [zone] 下的日期。 */
    fun today(): LocalDate = now().atZone(zone()).toLocalDate()
}

/** 每次读取设备当前时点和时区。 */
class SystemClock : Clock {
    override fun now(): Instant = Instant.now()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}

/**
 * 单调计时端口。
 *
 * 运行中的专注计时用单调时钟推进，不读系统墙钟，
 * 避免用户改时间造成负值或跳变。
 */
interface MonotonicTimer {
    /** 同次开机稳定的编号。无法确认时不跨进程推算经过时长。 */
    fun bootCount(): Int? = null

    /** 当前单调读数。 */
    fun nowNanos(): Long

    /** 从 [handleNanos] 起经过的时长。 */
    fun elapsedSince(handleNanos: Long): java.time.Duration =
        java.time.Duration.ofNanos(nowNanos() - handleNanos)
}

/**
 * 系统单调计时，用于运行中的专注计时。
 */
class SystemMonotonicTimer : MonotonicTimer {
    override fun nowNanos(): Long = System.nanoTime()
}

/**
 * 固定时钟，用于测试与合成数据。
 */
class FixedClock(
    private val instant: Instant,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) : Clock {
    override fun now(): Instant = instant
    override fun zone(): ZoneId = zoneId
}

/**
 * 可手动推进的时钟，用于跨午夜等场景的断言。
 */
class MutableClock(
    instant: Instant,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) : Clock {
    private var current: Instant = instant

    override fun now(): Instant = current

    override fun zone(): ZoneId = zoneId

    /** 推进到下一个午夜。 */
    fun advanceToNextMidnight() {
        current = current.atZone(zone()).toLocalDate().plusDays(1).atStartOfDay(zone()).toInstant()
    }

    /** 向前推进指定秒数。 */
    fun advanceSeconds(seconds: Long) {
        current = current.plusSeconds(seconds)
    }
}

/**
 * 可手动推进入的单调计时器。
 */
class FakeMonotonicTimer(
    private var nanos: Long = 0L,
    private val boot: Int? = 1,
) : MonotonicTimer {
    override fun bootCount(): Int? = boot
    override fun nowNanos(): Long = nanos

    /** 推进指定毫秒。 */
    fun advanceMillis(millis: Long) {
        nanos += millis * 1_000_000
    }

    /** 推进指定秒。 */
    fun advanceSeconds(seconds: Long) {
        nanos += seconds * 1_000_000_000
    }
}
