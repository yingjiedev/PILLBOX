package com.pillbox.core.model.period

import java.time.LocalDate

enum class EndCheckAction(internal val days: Long) {
    LATER(1),
    ONGOING(3),
}

/** 仅描述当前区间的填写进度。尚未到期或已关闭时仍可手动选择结束日。 */
@ConsistentCopyVisibility
data class EndCheck internal constructor(
    val period: BleedingPeriod,
    val today: LocalDate,
    val threshold: Int,
    val deferredUntil: LocalDate?,
) {
    val dayIndex: Int = (today.toEpochDay() - period.startDate.toEpochDay() + 1)
        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    val due: Boolean = threshold > 0 && threshold in END_CHECK_THRESHOLDS && dayIndex >= threshold &&
        (deferredUntil == null || today >= deferredUntil)
}

/** 以开始日为第 1 天，0 表示关闭提示。 */
val END_CHECK_THRESHOLDS: List<Int> = listOf(5, 8, 10, 0)

/** 按本地日历日计算，跨时区和夏令时不改写已保存的日期。 */
fun PeriodRecords.endChecks(today: LocalDate): List<EndCheck> {
    // 同日起始的多段记录由各自的 id 区分。若 id 本身不唯一，不能安全定位编辑目标。
    val counts = periods.groupingBy { it.id }.eachCount()
    return periods.asSequence()
        .filter { it.isOngoing && it.startDate <= today && counts[it.id] == 1 }
        .sortedWith(compareByDescending<BleedingPeriod> { it.startDate }.thenBy { it.id })
        .map { EndCheck(it, today, endCheckThreshold, endCheckDeferrals[it.id]) }
        .toList()
}

internal fun PeriodRecords.withEndCheckThreshold(days: Int): PeriodRecords? {
    if (days !in END_CHECK_THRESHOLDS) return null
    if (days == endCheckThreshold) return this
    return copy(
        endCheckThreshold = days,
        endCheckDeferrals = if (days == 0) emptyMap() else endCheckDeferrals,
    )
}

/** 回调只作用于当时看到的那一段。重试使用原提示日，不能从重试日再向后推。 */
internal fun PeriodRecords.changeEndCheck(
    check: EndCheck,
    action: EndCheckAction,
    today: LocalDate,
    undo: Boolean,
): PeriodRecords? {
    val id = check.period.id
    if (!check.due || check.threshold != endCheckThreshold || !check.period.isOngoing ||
        periods.singleOrNull { it.id == id } != check.period
    ) return null
    if (check.today > LocalDate.MAX.minusDays(action.days)) return null
    val requested = check.today.plusDays(action.days)
    val expected = if (undo) requested else check.deferredUntil
    val target = if (undo) check.deferredUntil else requested
    val current = endCheckDeferrals[id]
    if (current == target) return this
    if (check.today != today || current != expected) return null
    val updated = if (target == null) endCheckDeferrals - id else endCheckDeferrals + (id to target)
    return copy(endCheckDeferrals = updated)
}

/** 区间更正、结束和删除与清理该段延期必须一次保存。无变化的重试保留原延期。 */
internal fun PeriodRecords.replacePeriod(id: String, replacement: BleedingPeriod?): PeriodRecords {
    if (replacement != null && periods.singleOrNull { it.id == id } == replacement) return this
    return copy(
        periods = periods.filterNot { it.id == id } + listOfNotNull(replacement),
        endCheckDeferrals = endCheckDeferrals - id,
    )
}
