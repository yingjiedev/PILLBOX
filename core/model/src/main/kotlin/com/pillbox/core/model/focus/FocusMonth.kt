package com.pillbox.core.model.focus

import java.time.YearMonth

/** 一个自然月的统计。活跃日按日期升序排列，同一天完成多段也只占一天。 */
data class FocusMonthSummary(
    val month: YearMonth,
    val activeDays: List<FocusDayStat>,
) {
    val totalSeconds: Int = activeDays.sumOf { it.totalSeconds }
    val sessionCount: Int = activeDays.sumOf { it.sessionCount }
    val activeDayCount: Int get() = activeDays.size
    val isEmpty: Boolean get() = activeDays.isEmpty()
}

object FocusMonthlyStats {
    /** 不按当前时区换算开始或结束时点，跨月、跨年都保留原归属日。 */
    fun summarize(sessions: List<FocusSession>, month: YearMonth): FocusMonthSummary {
        val days = completedDayStats(sessions, month.atDay(1), month.lengthOfMonth())
        return FocusMonthSummary(month, days.filter { it.sessionCount > 0 })
    }
}
