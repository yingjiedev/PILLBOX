package com.pillbox.core.model.period

import java.time.LocalDate

/** 未填写时，日期在 amounts 中没有对应项。 */
enum class BleedingAmount(val label: String) {
    SPOTTING("点滴"),
    LIGHT("少量"),
    MODERATE("中等"),
    HEAVY("较多"),
}

/** replacement 为 null 表示删除区间。uncovered 只列出此次变更将失去全部覆盖的已有量值。 */
@ConsistentCopyVisibility
data class BleedingAmountPreview internal constructor(
    val original: BleedingPeriod,
    val replacement: BleedingPeriod?,
    val today: LocalDate,
    val uncovered: Map<LocalDate, BleedingAmount>,
    /** 结束日提示发起的操作还需复核当时的延期和设置。 */
    internal val endCheck: EndCheck? = null,
) {
    val requiresConfirmation: Boolean get() = uncovered.isNotEmpty()
}

/** 传入 null 清空当天。对未来或未覆盖日期写入量值时返回 null。 */
internal fun PeriodRecords.setAmount(
    date: LocalDate,
    amount: BleedingAmount?,
    today: LocalDate,
): PeriodRecords? {
    if (date > today) return null
    if (amount != null && date !in amounts && periods.none { it.covers(date) }) return null
    if (amounts[date] == amount) return this
    return copy(amounts = if (amount == null) amounts - date else amounts + (date to amount))
}

/** 仅检查有量值的日期，不展开整段日历。区间不唯一或新范围无效时返回 null。 */
internal fun PeriodRecords.previewPeriodChange(
    periodId: String,
    replacement: BleedingPeriod?,
    today: LocalDate,
): BleedingAmountPreview? {
    val original = periods.singleOrNull { it.id == periodId } ?: return null
    if (replacement != null) {
        if (replacement.id != periodId || replacement.startDate > today) return null
        val end = replacement.endDate
        if (end != null && end !in replacement.startDate..today) return null
    }
    val uncovered = amounts.filterKeys { date ->
        original.covers(date) && replacement?.covers(date) != true &&
            periods.none { it.id != periodId && it.covers(date) }
    }.toSortedMap()
    return BleedingAmountPreview(original, replacement, today, uncovered)
}

/** 以当前快照复核预览。有影响时必须明确选择保留或清除。过期的预览不能覆盖新记录。 */
internal fun PeriodRecords.confirmPeriodChange(
    preview: BleedingAmountPreview,
    today: LocalDate,
    confirmRemoval: Boolean? = null,
): PeriodRecords? {
    val id = preview.original.id
    val replacement = listOfNotNull(preview.replacement)
    // 保存已成功但结果未送达时，允许重复提交。此路径不改动任何数据。
    if (periods.filter { it.id == id } == replacement && (confirmRemoval == false || preview.uncovered.keys.none { it in amounts })) {
        return this
    }
    if (preview.requiresConfirmation && confirmRemoval == null) return null
    val current = previewPeriodChange(id, preview.replacement, today) ?: return null
    if (current != preview.copy(endCheck = null)) return null
    val check = preview.endCheck
    if (check != null && (check.period != preview.original || check !in endChecks(today))) return null
    val updated = replacePeriod(id, preview.replacement)
    return if (confirmRemoval == true) updated.copy(amounts = amounts - current.uncovered.keys) else updated
}

// 时区回拨后，今天可能早于已保存的日期。复核覆盖时仍需保护这些既有记录。
private fun BleedingPeriod.covers(date: LocalDate): Boolean =
    date >= startDate && (endDate == null || date <= endDate)
