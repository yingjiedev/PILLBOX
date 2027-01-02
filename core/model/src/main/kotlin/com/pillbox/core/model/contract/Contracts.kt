package com.pillbox.core.model.contract

import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusSessionEdit
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.model.store.savedState
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.time.LocalTime

/**
 * 跨模块接口。
 *
 * 语义以 [跨模块约定 §4](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md) 为准。
 *
 * 今日页只调用下列只读摘要与命令，不直接访问存储；
 * 模块之间不互相写，需要他模块数据时调它的只读接口。
 */

/**
 * 写操作的统一返回类型。
 *
 * 写接口必须可安全重试：无记录时撤销也返回成功。
 */
sealed interface WriteResult<out T> {

    /** 成功。 */
    data class Ok<T>(val value: T) : WriteResult<T>

    /** 失败。 */
    data class Error(val reason: Reason) : WriteResult<Nothing>

    /** 失败原因。 */
    enum class Reason {
        /** 该日期不属于任何药板。 */
        NO_BOARD_FOR_DATE,

        /** 该日期不支持当前操作，如对已结束的药板直接打卡。 */
        CLOSED_BOARD,
        /** 计划日期与已有药板重叠。 */
        OVERLAPPING_BOARD,
        /** 药板日期或粒序超出范围。 */
        INVALID_BOARD_START,
        /** 新的换板操作尚不可用，或发起操作时的当前板已经变更。 */
        BOARD_CHANGE_UNAVAILABLE,
        /** 服药日期或实际服用时点在未来。 */
        FUTURE_MEDICATION,
        /** 开启提醒但没有可用的提醒时间。 */
        INVALID_REMINDER_TIME,

        /** 没有正在进行的会话。 */
        NO_RUNNING_SESSION,

        /** 专注时长不是正数。 */
        INVALID_DURATION,

        /** 区间结束日早于开始日。 */
        INVALID_RANGE,

        /** 快记日期晚于今天。 */
        FUTURE_SYMPTOM,

        /** 快记字段与取值类型不匹配。 */
        INVALID_SYMPTOM_VALUE,

        /** 写入失败。 */
        WRITE_FAILED,

        /** 指定的专注会话不存在。 */
        SESSION_NOT_FOUND,

        /** 会话仍在运行中，先结束或取消再修改。 */
        SESSION_RUNNING,

        /** 已取消的会话不能修改，只能删除。 */
        SESSION_NOT_EDITABLE,

        /** 归属日不能晚于今天。 */
        FUTURE_SESSION,
    }
}

/**
 * 服药状态的只读端口。
 *
 * 提供方：药盒。调用方：经期（判断是否处于服药期间）。
 *
 * 只读，不参与写入：经期模块据此调整估算的说明方式，
 * 服药期间以实际记录为主，不做日历推断。
 */
interface MedicationStatus : ChangeSignal {
    val storageState: StateFlow<StorageState> get() = savedState

    /**
     * [date] 是否落在服药计划内。
     *
     * 药板覆盖该日期即视为服药期间，包括药板内的安慰剂日。
     */
    fun isOnMedication(date: LocalDate): Boolean
}

/**
 * 药盒模块。
 *
 * 提供方：药盒。调用方：今日页、药盒页。
 */
interface PillboxModule : MedicationStatus {
    /** 今日摘要，只读。 */
    fun todaySummary(): PillTodaySummary

    /**
     * 指定日期的摘要，只读。
     *
     * 界面用同一份日期取初值，避免与流错开一天（约定 §1.3 跨午夜）。
     */
    fun summaryOn(date: LocalDate): PillTodaySummary

    /**
     * 当前药板在 [today] 这一天的缩略图，只读。
     *
     * 今日页用它显示药板概览并提供进入药盒的入口；
     * 未建立药板时返回 null。
     */
    fun thumbnail(today: LocalDate): PillboxThumbnail?

    /**
     * 标记已服用。
     *
     * 同日重复标记覆盖同一行的 `takenAt`，不新增行。
     */
    fun markTaken(date: LocalDate): WriteResult<MedicationLog>

    /** 仅在用户确认「未服用」后调用。按操作时看到的药板和日期核对归属。 */
    fun markNotTaken(boardId: String, date: LocalDate): WriteResult<Unit>

    /** 撤销该日记录；无记录时幂等成功。 */
    fun undo(date: LocalDate): WriteResult<Unit>

    /** 换板或改提醒时间后重排提醒。 */
    fun refreshReminders()

    /** 读取闭区间内当前板的提醒计划，跳过已服用和明确标记未服用的日期。 */
    fun reminderPlan(from: LocalDate, through: LocalDate): ReminderPlan?

    /**
     * 当前提醒设置。
     *
     * 未设置过时为 `enabled = false`、`time = null`。
     */
    fun reminderSettings(): ReminderSettings

    /**
     * 启停提醒并修改提醒时间。
     *
     * [time] 为 null 表示不改动时间；关闭提醒时保留上次设置的时间。
     * 开启提醒但没有时间时返回 [WriteResult.Reason.INVALID_REMINDER_TIME]，不写入。
     */
    fun updateReminder(enabled: Boolean, time: LocalTime?): WriteResult<ReminderSettings>
}

/**
 * 经期模块。
 *
 * 提供方：经期。调用方：今日页、经期页。
 */
interface PeriodModule : ChangeSignal {
    /** 今日摘要，只读。 */
    fun todaySummary(): PeriodTodaySummary

    /** 读取指定日期的症状快记；该日无记录时为 null。 */
    fun symptoms(date: LocalDate): SymptomDay?

    /**
     * 设置症状的一项。
     *
     * [value] 为 null 表示清除该项，其他字段不受影响。
     * [date] 晚于今天时返回 [WriteResult.Reason.FUTURE_SYMPTOM]，不能提前记录快记。
     */
    fun setSymptom(date: LocalDate, field: SymptomField, value: SymptomLevel?): WriteResult<Unit>

    /**
     * 读取闭区间内已填写的快记，按日期升序。
     *
     * 用于回看历史；四项都为空的日期不返回。
     */
    fun symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay>

    /** 读取出血区间。 */
    fun periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod>

    /**
     * 在 [date] 开始一段出血。
     *
     * 该日期已被进行中的区间覆盖时返回那一段，不新建；便于重复点击安全重试。
     * [date] 晚于今天时返回 [WriteResult.Reason.INVALID_RANGE]，不能提前记录出血。
     */
    fun startBleeding(date: LocalDate): WriteResult<BleedingPeriod>

    /**
     * 把覆盖 [date] 的进行中区间结束在该日。
     *
     * 没有进行中的区间时幂等成功；已有多个进行中区间时结束开始日最晚的那一段。
     * [date] 晚于今天时返回 [WriteResult.Reason.INVALID_RANGE]。
     */
    fun endBleeding(date: LocalDate): WriteResult<Unit>

    /**
     * 按 [BleedingPeriod.id] upsert 出血区间。
     *
     * 结束日早于开始日、开始日或结束日晚于今天时返回
     * [WriteResult.Reason.INVALID_RANGE]，不写入。
     */
    fun upsertPeriod(period: BleedingPeriod): WriteResult<BleedingPeriod>

    /** 删除出血区间；不存在时幂等成功。 */
    fun deletePeriod(id: String): WriteResult<Unit>
}

/** 症状的四个字段。 */
enum class SymptomField(val label: String) {
    PAIN("痛经"),
    MOOD("情绪"),
    ENERGY("精力"),
    SLEEP("睡眠"),
}

/**
 * 症状字段的值。
 *
 * 密封类型让「未填写」与「用户主动选的值」在类型层面就是两件事。
 */
sealed interface SymptomLevel {
    data class Pain(val level: com.pillbox.core.model.period.PainLevel) : SymptomLevel
    data class Mood(val level: com.pillbox.core.model.period.MoodLevel) : SymptomLevel
    data class Energy(val level: com.pillbox.core.model.period.EnergyLevel) : SymptomLevel
    data class Sleep(val level: com.pillbox.core.model.period.SleepLevel) : SymptomLevel
}

/**
 * 专注模块。
 *
 * 提供方：专注。调用方：今日页、专注页。
 */
interface FocusModule : ChangeSignal {
    /** 今日摘要，只读。 */
    fun todaySummary(): FocusTodaySummary

    /** 读取指定日期的会话列表，只读。 */
    fun sessionsOn(date: LocalDate): List<FocusSession>

    /** 读取闭区间内的会话列表，只读；用于回看历史。 */
    fun sessionsIn(from: LocalDate, to: LocalDate): List<FocusSession>

    /** 有会话记录的日期，按日期倒序，只读；用于列出历史日期。 */
    fun sessionDates(): List<LocalDate>

    /** 指定日期所在周的统计，只读。周从周一开始，会话按开始日整段归属。 */
    fun weekSummary(date: LocalDate): FocusWeekSummary

    /**
     * 更正一段已结束的会话。
     *
     * 只开放归属日与累计时长；运行中与已取消的会话不能更正。
     * 会话不存在时返回 [WriteResult.Reason.SESSION_NOT_FOUND]。
     */
    fun updateSession(edit: FocusSessionEdit): WriteResult<FocusSession>

    /**
     * 删除一段会话。
     *
     * 删除不存在的会话幂等成功；运行中的会话不能删除。
     */
    fun deleteSession(id: String): WriteResult<Unit>

    /** 开始一段专注。 */
    fun start(presetSeconds: Int): WriteResult<FocusSession>

    /** 暂停当前会话。 */
    fun pause(): WriteResult<Unit>

    /** 继续当前会话。 */
    fun resume(): WriteResult<Unit>

    /** 结束并结算当前会话；重复提交返回已结算会话，不二次累加。 */
    fun finish(): WriteResult<FocusSession>

    /** 取消当前会话，不计入合计。 */
    fun cancel(): WriteResult<Unit>
}
