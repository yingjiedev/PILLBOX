package com.pillbox.core.model.today

import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.focus.FocusDayStat
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.focus.completedDayStats
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.period.PeriodDayReview
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.store.StorageState
import java.time.LocalDate

/** 某一模块为 null 表示暂不可读，不能展示为当天没有记录。 */
data class DayReview(
    val date: LocalDate,
    val medication: PillTodaySummary?,
    val period: PeriodDayReview?,
    val focus: FocusDayStat?,
    val isFuture: Boolean,
)

private val StorageState.readable get() = isLoaded && this != StorageState.CLEAR_FAILED

/** 只读选中的本地日。药板按当日查找，专注与周、月统计复用完成会话的归属规则。 */
fun reviewDay(
    date: LocalDate,
    pillbox: PillboxModule,
    period: PeriodService,
    focus: FocusService,
    today: LocalDate,
): DayReview {
    val medication = if (pillbox.storageState.value.readable) pillbox.summaryOn(date) else null
    val daily = if (period.storageState.value.readable) period.reviewOn(date) else null
    val focusDay = when (focus.storageState.value) {
        FocusStorageState.LOADING, FocusStorageState.LOAD_FAILED, FocusStorageState.CLEAR_FAILED -> null
        else -> completedDayStats(focus.sessionsOn(date), date, 1).single()
    }
    return DayReview(date, medication, daily, focusDay, isFuture = date > today)
}
