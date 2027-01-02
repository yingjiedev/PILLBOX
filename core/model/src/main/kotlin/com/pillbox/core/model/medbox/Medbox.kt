package com.pillbox.core.model.medbox

import com.pillbox.core.model.OffsetMinutes
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 漏服、补服与调整用药的引导文案。
 *
 * 药盒页与今日页共用同一句提示，避免两处措辞不一致；
 * 只给出查阅说明书或咨询药师的指引，不提供具体补服剂量建议。
 */
object MedicationGuidance {

    /** 引导文案。 */
    const val TEXT: String = "涉及漏服、补服或调整用药，请查阅当地药品说明书或咨询药师。"
}

/**
 * 药片类型。
 *
 * 以文字和形状区分，颜色只作辅助识别。
 */
enum class PillKind {
    /** 活性片。 */
    ACTIVE,

    /** 安慰剂。 */
    PLACEBO,
    ;

    /** 中文文案。 */
    val label: String
        get() = when (this) {
            ACTIVE -> "活性片"
            PLACEBO -> "安慰剂"
        }
}

/**
 * 药板。
 *
 * @param id 客户端生成的标识。
 * @param startDate 起始日期。
 * @param pillCount 药板容量，首版为 28。
 * @param activeCount 前 [activeCount] 粒为活性片，其余为安慰剂。
 * @param createdAt 创建时点。
 * @param lastPlannedDate 用户选择的最后一个记录计划日，含当天。未指定时覆盖整板。
 */
data class PillBoard(
    val id: String,
    val startDate: LocalDate,
    val pillCount: Int = DEFAULT_PILL_COUNT,
    val activeCount: Int = DEFAULT_ACTIVE_COUNT,
    val createdAt: Instant,
    val lastPlannedDate: LocalDate? = null,
) {
    /** 计划覆盖的粒数。提前结束计划不改变药板容量和药片类型。 */
    val plannedCount: Int = lastPlannedDate?.let {
        val offset = ChronoUnit.DAYS.between(startDate, it)
        require(offset in 0L until pillCount.toLong()) { "截止日超出药板日期范围" }
        offset.toInt() + 1
    } ?: pillCount

    /** 记录计划覆盖的最后一天。 */
    val endDate: LocalDate get() = lastPlannedDate ?: startDate.plusDays((pillCount - 1).toLong())

    /** 该日期对应的粒序；不在本板内时为 null。 */
    fun indexOf(date: LocalDate): Int? {
        val offset = ChronoUnit.DAYS.between(startDate, date)
        if (offset < 0 || offset >= plannedCount) return null
        return (offset + 1).toInt()
    }

    /** 整板该粒序对应的原日期，含已结束计划之后的粒序，供变更预览使用。 */
    fun dateOf(index: Int): LocalDate? {
        if (index < 1 || index > pillCount) return null
        return startDate.plusDays((index - 1).toLong())
    }

    /** 该粒序的药片类型。 */
    fun kindOf(index: Int): PillKind =
        if (index <= activeCount) PillKind.ACTIVE else PillKind.PLACEBO

    /** 该日期的药片类型；不在本板内时为 null。 */
    fun kindOn(date: LocalDate): PillKind? = indexOf(date)?.let { kindOf(it) }

    companion object {
        /** 首版药板容量。 */
        const val DEFAULT_PILL_COUNT: Int = 28

        /** 首版活性片数量：优思悦 28 粒板为 24 活性 + 4 安慰剂。 */
        const val DEFAULT_ACTIVE_COUNT: Int = 24
    }
}

/** 两种明确的记录共用计划日归属。只有实际服用记录才有服用时点。 */
sealed interface PillDayRecord {
    val boardId: String
    val date: LocalDate
}

/** 用户明确选择的未服用标记，不从缺少打卡、提醒过期或时间流逝推断。 */
data class NotTakenMark(
    override val boardId: String,
    override val date: LocalDate,
) : PillDayRecord

/**
 * 服药记录。
 *
 * 自然键为 `(boardId, date)`：同一天再次标记覆盖同一行的 [takenAt]，不新增行。
 *
 * @param id 客户端生成的标识。
 * @param boardId 所属药板。
 * @param date 归属的本地日历日期。补记由调用方显式传入。
 * @param takenAt 实际服用时点。
 * @param offsetMinutes 写入时的本地偏移，用于按当时钟点展示历史。
 */
data class MedicationLog(
    val id: String,
    override val boardId: String,
    override val date: LocalDate,
    val takenAt: Instant,
    val offsetMinutes: OffsetMinutes,
) : PillDayRecord

/** 编辑器只显示到秒。原样保存时保留原始精度，回拨当天更正时优先使用原偏移。 */
fun resolveMedicationTime(local: LocalDateTime, zone: ZoneId, original: OffsetDateTime?): OffsetDateTime? {
    if (original?.toLocalDateTime()?.withNano(0) == local) return original
    val offsets = zone.rules.getValidOffsets(local)
    val offset = original?.offset?.takeIf { it in offsets } ?: offsets.firstOrNull() ?: return null
    return OffsetDateTime.of(local, offset)
}

/**
 * 药盒模块给今日页的摘要。
 *
 * 未建立药板时为 [NotConfigured]，界面显示设置入口。
 */
sealed interface PillTodaySummary {

    /** 尚未建立药板。 */
    data object NotConfigured : PillTodaySummary

    /** 已有药板，今天未被任何药板覆盖。 */
    data object NoPlanForToday : PillTodaySummary

    /** 已建立药板时的今日状态。 */
    data class Configured(val state: PillState) : PillTodaySummary
}

/**
 * 药盒今日状态。
 *
 * @param boardId 所属药板。
 * @param pillIndex 粒序，1…28。
 * @param pillKind 药片类型。
 * @param planDate 该粒对应的日期，等于今天。
 * @param record 今日记录状态。
 * @param reminderTime 当前启用的每日提醒时间，关闭时为 null。
 * @param canEditRecord 当前日期的记录是否可以标记或撤销。
 * @param savedReminderTime 已保存的提醒时间，关闭后仍保留。只读药板不显示当前提醒设置。
 */
data class PillState(
    val boardId: String,
    val pillIndex: Int,
    val pillKind: PillKind,
    val planDate: LocalDate,
    val record: PillRecordState,
    val reminderTime: LocalTime?,
    val canEditRecord: Boolean = true,
    val savedReminderTime: LocalTime? = reminderTime,
)

/**
 * 某一天的服药记录状态。
 *
 * 「未记录」是独立的记录状态，不等于未服用；状态由模块派生，不落库为字段。
 */
sealed interface PillRecordState {

    /** 尚未记录。 */
    data object NotRecorded : PillRecordState

    /** 用户已明确标记未服用。 */
    data object NotTaken : PillRecordState

    /** 已服用。 */
    data class Taken(
        val takenAt: Instant,
        val offsetMinutes: OffsetMinutes,
    ) : PillRecordState
}
