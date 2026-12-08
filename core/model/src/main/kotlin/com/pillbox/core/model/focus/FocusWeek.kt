package com.pillbox.core.model.focus

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * 专注周统计的口径。
 *
 * 周起始日为周一，与合成数据的基准日 2026-12-07（周一）对齐。
 * 统计只按会话的归属日 [FocusSession.date] 计算：跨午夜会话整段计入开始日，
 * 不在周界处拆分（跨模块约定 §1.2）。
 */
object FocusWeek {

    /** 一周的第一天：周一。 */
    val FIRST_DAY_OF_WEEK: DayOfWeek = DayOfWeek.MONDAY

    /** 一周的天数。 */
    const val DAYS_IN_WEEK: Long = 7

    /** [date] 所在周的周一。 */
    fun startOf(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(FIRST_DAY_OF_WEEK))

    /** [date] 所在周的周日。 */
    fun endOf(date: LocalDate): LocalDate =
        startOf(date).plusDays(DAYS_IN_WEEK - 1)
}

/**
 * 某一天在周统计里的合计。
 *
 * @param date 本地日历日期。
 * @param totalSeconds 该日已完成的会话合计秒数。
 * @param sessionCount 该日已完成的会话数。
 */
data class FocusDayStat(
    val date: LocalDate,
    val totalSeconds: Int,
    val sessionCount: Int,
)

/**
 * 一周的专注统计。
 *
 * @param weekStart 本周的周一。
 * @param totalSeconds 本周已完成的会话合计秒数。
 * @param sessionCount 本周已完成的会话数。
 * @param days 一周七天的每日合计，按周一到周日升序；没有记录的日期合计为零。
 */
data class FocusWeekSummary(
    val weekStart: LocalDate,
    val totalSeconds: Int,
    val sessionCount: Int,
    val days: List<FocusDayStat>,
) {

    /** 本周的周日。 */
    val weekEnd: LocalDate get() = weekStart.plusDays(FocusWeek.DAYS_IN_WEEK - 1)

    /**
     * 本周没有已完成的会话。
     *
     * 界面据此显示「本周还没有记录」，而不是把 0 分钟当成一个统计结果。
     */
    val isEmpty: Boolean get() = sessionCount == 0

    /** 某一天的合计；不在这一周内时为 null。 */
    fun statOn(date: LocalDate): FocusDayStat? = days.firstOrNull { it.date == date }
}

/**
 * 周统计的计算规则。
 *
 * 纯函数，不依赖存储与界面，便于用普通 JVM 测试覆盖
 * （跨月、跨年、跨午夜与无记录）。
 */
object FocusWeeklyStats {

    /**
     * 统计包含 [date] 的那一周。
     *
     * 口径：
     * - 只计已完成的会话；已取消与进行中的会话不计入合计与段数。
     * - 按会话的归属日归属，整段计入开始日所在的周，不在周界拆分。
     * - 没有记录时合计与段数都是零，界面显示「本周还没有记录」。
     */
    fun summarize(sessions: List<FocusSession>, date: LocalDate): FocusWeekSummary {
        val start = FocusWeek.startOf(date)
        val days = (0 until FocusWeek.DAYS_IN_WEEK).map { offset ->
            val day = start.plusDays(offset)
            val completed = sessions.filter {
                it.date == day && it.status == FocusStatus.COMPLETED
            }
            FocusDayStat(
                date = day,
                totalSeconds = completed.sumOf { it.activeSeconds },
                sessionCount = completed.size,
            )
        }
        return FocusWeekSummary(
            weekStart = start,
            totalSeconds = days.sumOf { it.totalSeconds },
            sessionCount = days.sumOf { it.sessionCount },
            days = days,
        )
    }
}
