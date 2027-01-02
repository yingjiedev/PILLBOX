package com.pillbox.core.model.medbox

import java.time.LocalDate

/**
 * 药板缩略图里的一格。
 *
 * @param index 粒序，1…28。
 * @param date 该粒的计划日期。
 * @param kind 药片类型。
 * @param state 该粒当前的记录状态。
 * @param writable 该粒此刻是否还能写入记录；换板后只有刚换下那块板的最后一天还能补记。
 */
data class PillboxThumbnailSlot(
    val index: Int,
    val date: LocalDate,
    val kind: PillKind,
    val state: PillboxThumbnailState,
    val writable: Boolean = true,
)

/**
 * 缩略图里区分「计划、未记录、已服用与未服用」。
 *
 * 与药盒页的显示口径一致：状态由记录派生，不落库为字段（约定 §2.3）。
 */
enum class PillboxThumbnailState {

    /** 已服用。 */
    TAKEN,

    /** 用户明确标记未服用。 */
    NOT_TAKEN,

    /** 计划日期已到，但没有记录。 */
    NOT_RECORDED,

    /** 未来的计划日期。 */
    PLANNED,
}

/**
 * 药板缩略图。
 *
 * 今日页用它显示当前药板概览并进入药盒；
 * 只含粒序、日期、类型与记录状态，不含服用时点等明细。
 *
 * @param boardId 所属药板。
 * @param startDate 起始日期。
 * @param endDate 结束日期。
 * @param pillCount 药板容量。
 * @param activeCount 活性片数量。
 * @param todayIndex 今天对应的粒序；今天不在本板内时为 null。
 * @param slots 全部粒的缩略状态。
 */
data class PillboxThumbnail(
    val boardId: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val pillCount: Int,
    val activeCount: Int,
    val todayIndex: Int?,
    val slots: List<PillboxThumbnailSlot>,
) {

    /** 只计真实记录，不用今天的粒序代替已经记录的粒数。 */
    val takenCount: Int get() = slots.count { it.state == PillboxThumbnailState.TAKEN }

    val notTakenCount: Int get() = slots.count { it.state == PillboxThumbnailState.NOT_TAKEN }

    val unrecordedCount: Int get() = slots.count { it.state == PillboxThumbnailState.NOT_RECORDED }

    val plannedCount: Int get() = slots.count { it.state == PillboxThumbnailState.PLANNED }

    /** 安慰剂数量。 */
    val placeboCount: Int get() = pillCount - activeCount

    /**
     * 最近的、计划日期早于 [date] 且仍可写入的一天。
     *
     * 用于「跨日补记」：昨天或更早漏记时，今日页给出补记入口。
     * 未来日期、已记录日期与已经不能写入的日期都不算，
     * 避免界面提示可以补记、实际写入却被拒绝。
     */
    fun latestMissingDateBefore(date: LocalDate): LocalDate? =
        slots
            .filter { it.date.isBefore(date) && it.state == PillboxThumbnailState.NOT_RECORDED && it.writable }
            .maxByOrNull { it.date }
            ?.date
}
