package com.pillbox.core.model.period

import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.levelOf
import com.pillbox.core.model.contract.levels
import java.time.LocalDate
import java.time.YearMonth

data class SymptomFieldBreakdown(
    val field: SymptomField,
    /** 按该项的选项顺序排列，包括 0 天的选项。 */
    val daysByLevel: Map<SymptomLevel, Int>,
) {
    val filledDays: Int get() = daysByLevel.values.sum()
}

data class PeriodMonthReview(
    val bleedingByDate: Map<LocalDate, List<BleedingPeriod>>,
    val symptomDays: List<SymptomDay>,
    val commonSymptoms: Map<LocalDate, Set<CommonSymptom>> = emptyMap(),
) {
    val recordedDates: Set<LocalDate> get() = symptomDays.mapTo(mutableSetOf()) { it.date } + commonSymptoms.keys

    fun matchingDates(symptom: CommonSymptom): List<LocalDate> =
        commonSymptoms.filterValues { symptom in it }.keys.sortedDescending()

    /** 四项快记各自的已填天数和选项天数。 */
    val symptomBreakdown: List<SymptomFieldBreakdown>
        get() = SymptomField.entries.map { field ->
            val counts = symptomDays.mapNotNull { it.levelOf(field) }.groupingBy { it }.eachCount()
            SymptomFieldBreakdown(field, field.levels().associateWith { counts[it] ?: 0 })
        }

    /** 按日期升序返回选中状态命中的完整快记。 */
    fun matchingSymptomDays(field: SymptomField, level: SymptomLevel): List<SymptomDay> =
        symptomDays.filter { it.levelOf(field) == level }
}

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

    val common = commonSymptoms.filter { (date, values) -> date in monthStart..monthEnd && values.isNotEmpty() }
    return PeriodMonthReview(bleedingByDate, symptomDays, common)
}
