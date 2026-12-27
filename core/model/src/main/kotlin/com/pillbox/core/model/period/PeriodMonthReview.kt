package com.pillbox.core.model.period

import java.time.LocalDate
import java.time.YearMonth

data class PeriodMonthReview(
    val bleedingByDate: Map<LocalDate, List<BleedingPeriod>>,
    val symptomDays: List<SymptomDay>,
)

/** 从同一份记录快照提取当月实际出血日期和已填写的快记。 */
fun PeriodRecords.reviewMonth(month: YearMonth, today: LocalDate): PeriodMonthReview {
    val monthStart = month.atDay(1)
    val monthEnd = month.atEndOfMonth()
    val bleedingByDate = mutableMapOf<LocalDate, MutableList<BleedingPeriod>>()

    for (period in periods) {
        val first = maxOf(period.startDate, monthStart)
        val last = minOf(period.endDate ?: today, monthEnd)
        if (first > last) continue
        // 只展开本月交集。同一天的多段记录归入同一个日期。
        for (day in first.dayOfMonth..last.dayOfMonth) {
            bleedingByDate.getOrPut(month.atDay(day)) { mutableListOf() }.add(period)
        }
    }

    val symptomDays = symptoms
        .filter { it.date in monthStart..monthEnd && !it.isEmpty }
        .distinctBy { it.date }
        .sortedBy { it.date }

    return PeriodMonthReview(bleedingByDate, symptomDays)
}
