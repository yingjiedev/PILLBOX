package com.pillbox.core.model.medbox

import java.time.LocalDate
import java.time.YearMonth

/** 只按药板计划日归属，实际服用时间的更正不会跨月移动记录。 */
data class PillMonthReview(
    val month: YearMonth,
    val today: LocalDate,
    val slots: List<PillSlot>,
) {
    val takenDays = slots.count { it.date <= today && it.log != null }
    val notTakenDays = slots.count { it.date <= today && it.notTaken }
    val recordedDays = takenDays + notTakenDays
    val unrecordedDays = slots.count { it.date <= today && !it.recorded }
    val futureDays = slots.count { it.date > today }
}
