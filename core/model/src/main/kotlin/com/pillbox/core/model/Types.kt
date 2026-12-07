package com.pillbox.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 跨模块共享的基础类型。
 *
 * 语义以 [docs/module-contracts.md](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md) 为准：
 *
 * - [LocalDate] 表示「哪一天」，所有归属判断都用它，不从 [Instant] 反推历史归属。
 * - [Instant] 表示「那一刻」，只用于展示、排序与审计。
 * - [offsetMinutes] 与 [Instant] 成对保存，仅用于按当时钟点展示历史。
 */

/** 写入时的本地偏移，单位为分钟，相对 UTC。 */
typealias OffsetMinutes = Int

/**
 * 生成记录标识。
 *
 * 设备离线，且多个入口会并发创建记录，因此不用数据库自增，
 * 改由客户端生成 UUID。
 */
object RecordId {
    /** 生成一个新的记录标识。 */
    fun newId(): String = java.util.UUID.randomUUID().toString()
}

/**
 * 每日提醒时间。
 *
 * 用户设置用 `HH:mm` 本地时间表示；未设置提醒时为 null，不使用默认时间假装已设置。
 */
typealias ReminderTime = LocalTime

/** 时区。 */
typealias Zone = ZoneId

/** 本地日历日期。 */
typealias Date = LocalDate

/** 实际事件时点。 */
typealias Moment = Instant
