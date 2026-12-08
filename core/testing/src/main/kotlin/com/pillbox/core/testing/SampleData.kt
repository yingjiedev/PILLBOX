package com.pillbox.core.testing

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SymptomDay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * 合成数据与测试替身。
 *
 * 公开仓库里的样本与测试数据一律使用合成数据，不包含任何真实健康记录。
 * 数据取自 [首版验收合成数据](https://github.com/yingjiedev/PILLBOX/blob/main/docs/acceptance/synthetic-data.md)，
 * 字段语义见 [跨模块约定](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md)。
 */
object SampleData {

    /** 基准日：2026-12-07（周一）。 */
    val BASE_DATE: LocalDate = LocalDate.of(2026, 12, 7)

    /** 基准时区：Asia/Shanghai（UTC+8）。 */
    val ZONE: ZoneOffset = ZoneOffset.ofHours(8)

    /** 固定时钟：2026-12-07T09:30:00+08:00。 */
    fun baseClock(): Clock = FixedClock(
        instant = at(2026, 12, 7, 9, 30),
        zoneId = ZONE,
    )

    /** 药板 A：起始 2026-11-25，覆盖到 2026-12-22。 */
    fun boardA(): PillBoard = PillBoard(
        id = "brd_a",
        startDate = LocalDate.of(2026, 11, 25),
        pillCount = 28,
        activeCount = 24,
        createdAt = at(2026, 11, 25, 9, 0),
    )

    /** 药板 B：起始 2026-12-23，覆盖到 2027-01-19。 */
    fun boardB(): PillBoard = PillBoard(
        id = "brd_b",
        startDate = LocalDate.of(2026, 12, 23),
        pillCount = 28,
        activeCount = 24,
        createdAt = at(2026, 12, 23, 9, 0),
    )

    /** 药板 C：起始 2028-02-20，跨越闰日。 */
    fun boardC(): PillBoard = PillBoard(
        id = "brd_c",
        startDate = LocalDate.of(2028, 2, 20),
        pillCount = 28,
        activeCount = 24,
        createdAt = at(2028, 2, 20, 9, 0),
    )

    /** 基准日的服药记录：第 13 粒已服用，展示时间 09:12。 */
    fun baseDoseLog(): MedicationLog = MedicationLog(
        id = "log_13",
        boardId = "brd_a",
        date = BASE_DATE,
        takenAt = at(2026, 12, 7, 9, 12),
        offsetMinutes = 480,
    )

    /** 正在出血的区间 BL-2。 */
    fun ongoingBleeding(): BleedingPeriod = BleedingPeriod(
        id = "bl_02",
        startDate = LocalDate.of(2026, 12, 6),
        endDate = null,
    )

    /**
     * 相对 [today] 的进行中出血区间。
     *
     * 今日页的三张卡必须显示同一个「今天」，
     * 因此合成数据按应用时钟的今天生成，而不是写死基准日。
     */
    fun ongoingBleedingSince(today: LocalDate): BleedingPeriod = BleedingPeriod(
        id = "bl_02",
        startDate = today.minusDays(1),
        endDate = null,
    )

    /**
     * 相对 [today] 的已完成专注会话：25 分钟。
     *
     * 归属日为今天，与今日页的「今日累计」口径一致。
     */
    fun completedFocusSessionOn(today: LocalDate, clock: Clock): FocusSession {
        val startedAt = clock.now().minusSeconds(25 * 60L)
        return FocusSession(
            id = "f_01",
            date = today,
            startedAt = startedAt,
            offsetMinutes = java.time.OffsetDateTime.ofInstant(startedAt, clock.zone())
                .offset.totalSeconds / 60,
            endedAt = clock.now(),
            activeSeconds = 25 * 60,
            status = FocusStatus.COMPLETED,
        )
    }

    /**
     * 相对 [today] 的症状快记：主动选择「无痛经」，其余三项未填写。
     */
    fun symptomOn(today: LocalDate): SymptomDay = SymptomDay(
        date = today,
        pain = PainLevel.NONE,
    )

    /** 基准日的症状快记：主动选择「无痛经」，其余三项未填写。 */
    fun baseSymptom(): SymptomDay = SymptomDay(
        date = BASE_DATE,
        pain = PainLevel.NONE,
    )

    /** 基准日的已完成专注会话：09:30 → 09:55，25 分钟。 */
    fun baseFocusSession(): FocusSession = FocusSession(
        id = "f_01",
        date = BASE_DATE,
        startedAt = at(2026, 12, 7, 9, 30),
        offsetMinutes = 480,
        endedAt = at(2026, 12, 7, 9, 55),
        activeSeconds = 25 * 60,
        status = FocusStatus.COMPLETED,
    )

    /** 已取消的专注会话 F-3，不计入合计。 */
    fun cancelledFocusSession(): FocusSession = FocusSession(
        id = "f_03",
        date = BASE_DATE,
        startedAt = at(2026, 12, 7, 16, 0),
        offsetMinutes = 480,
        endedAt = at(2026, 12, 7, 16, 10),
        activeSeconds = 10 * 60,
        status = FocusStatus.CANCELLED,
    )

    /** 把本地日期时间转成基准时区下的时点。 */
    fun at(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Instant = LocalDateTime.of(year, month, day, hour, minute).atZone(ZONE).toInstant()
}
