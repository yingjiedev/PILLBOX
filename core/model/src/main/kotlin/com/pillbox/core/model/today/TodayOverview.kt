package com.pillbox.core.model.today

import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.period.PeriodTodaySummary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * 今日页的派生视图模型。
 *
 * 今日页不拥有业务状态：这里只把三个模块的摘要与药板缩略图汇总成界面需要的结构，
 * 并派生「现在能不能标记 / 能不能撤销 / 有没有可补记的昨天」这类规则，
 * 让这些规则可以在普通 JVM 测试里验证，而不依赖界面（约定 §3.1）。
 */
data class TodayOverview(
    val medication: MedicationOverview,
    val period: PeriodTodaySummary,
    val focus: FocusTodaySummary,
    /** 药板缩略图；未建立药板时为 null。 */
    val thumbnail: PillboxThumbnail?,
    /**
     * 今日所在周的专注统计。
     *
     * 会话被更正或删除后，今日页与专注页读同一份记录，周合计同步更新。
     */
    val focusWeek: FocusWeekSummary,
    /** 未传入时保留原有的最近一次补记入口。 */
    val yesterdayReview: YesterdayReview? = null,
) {
    val yesterdayPrompt: YesterdayPrompt? get() = yesterdayReview?.prompt

    /** 已单独处理昨天时，历史入口只指向更早的日期，忽略昨天也不会重新显示它。 */
    val backfillDate: LocalDate?
        get() = if (yesterdayReview == null) medication.backfillDate else yesterdayReview.earlierDate

    companion object {

        /**
         * 由三个模块的摘要与药板缩略图汇总出今日页视图模型。
         *
         * 当日缩略图只覆盖一块药板。昨日提示使用独立的按日查询结果，支持跨板和计划结束。
         */
        fun of(
            medication: PillTodaySummary,
            period: PeriodTodaySummary,
            focus: FocusTodaySummary,
            thumbnail: PillboxThumbnail?,
            focusWeek: FocusWeekSummary,
            yesterdayReview: YesterdayReview? = null,
        ): TodayOverview = TodayOverview(
            medication = MedicationOverview.of(medication, thumbnail),
            period = period,
            focus = focus,
            thumbnail = thumbnail,
            focusWeek = focusWeek,
            yesterdayReview = yesterdayReview,
        )
    }
}

/**
 * 服药卡状态。
 *
 * 三种情况对应三种文案与操作：未建立药板、今天没有计划、今天有计划。
 */
sealed interface MedicationOverview {

    /** 现在能否标记已服用。 */
    val canMark: Boolean get() = false

    /** 能否发起「未服用」确认。 */
    val canMarkNotTaken: Boolean get() = false

    /** 现在能否撤销今天的记录。 */
    val canUndo: Boolean get() = false

    /** 可以补记的最近一天；没有时为 null。 */
    val backfillDate: LocalDate? get() = null

    /** 尚未建立药板：显示设置入口。 */
    data object NotConfigured : MedicationOverview

    /** 已建立药板，但今天没有对应的粒序。 */
    data object NoPlanToday : MedicationOverview

    /**
     * 今天有计划。
     *
     * @param boardId 确认操作时核对的药板标识。
     * @param pillIndex 粒序，1…28。
     * @param pillKind 药片类型。
     * @param planDate 计划日期，等于今天。
     * @param reminderTime 当前启用的每日提醒时间，关闭时为 null。
     * @param savedReminderTime 已保存的提醒时间，关闭后仍保留。
     * @param record 今天的记录状态。
     * @param canEdit 该日期是否还能写入；只读回看时为 false。
     * @param backfillDate 可补记的最近一天；没有时为 null。
     */
    data class Scheduled(
        val boardId: String,
        val pillIndex: Int,
        val pillKind: PillKind,
        val planDate: LocalDate,
        val reminderTime: LocalTime?,
        val record: PillRecordState,
        val canEdit: Boolean,
        override val backfillDate: LocalDate?,
        val savedReminderTime: LocalTime? = reminderTime,
    ) : MedicationOverview {

        override val canMark: Boolean get() = canEdit && record is PillRecordState.NotRecorded

        val notTaken: Boolean get() = record == PillRecordState.NotTaken

        override val canMarkNotTaken: Boolean get() = canEdit && !notTaken

        override val canUndo: Boolean get() = canEdit && record != PillRecordState.NotRecorded

        /** 今天的实际服用时点；未记录时为 null。 */
        val takenAt: Instant? get() = (record as? PillRecordState.Taken)?.takenAt

        /** 写入时的本地偏移，用于按当时钟点展示历史。 */
        val offsetMinutes: Int get() = (record as? PillRecordState.Taken)?.offsetMinutes ?: 0
    }

    companion object {

        fun of(summary: PillTodaySummary, thumbnail: PillboxThumbnail?): MedicationOverview =
            when (summary) {
                PillTodaySummary.NotConfigured -> NotConfigured
                PillTodaySummary.NoPlanForToday -> NoPlanToday
                is PillTodaySummary.Configured -> Scheduled(
                    boardId = summary.state.boardId,
                    pillIndex = summary.state.pillIndex,
                    pillKind = summary.state.pillKind,
                    planDate = summary.state.planDate,
                    reminderTime = summary.state.reminderTime,
                    savedReminderTime = summary.state.savedReminderTime,
                    record = summary.state.record,
                    canEdit = summary.state.canEditRecord,
                    backfillDate = thumbnail?.latestMissingDateBefore(summary.state.planDate),
                )
            }
    }
}

/**
 * 专注卡是否可以开始计时。
 *
 * 已有运行中或暂停中的会话时不重复开始，由专注页负责暂停与结束。
 */
val FocusTodaySummary.canStart: Boolean get() = running == null
