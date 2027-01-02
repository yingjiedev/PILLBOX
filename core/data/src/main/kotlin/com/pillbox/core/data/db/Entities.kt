package com.pillbox.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SleepLevel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * 本地数据库表结构。
 *
 * 字段语义见 [docs/storage.md](https://github.com/yingjiedev/PILLBOX/blob/main/docs/storage.md)
 * 与 [跨模块约定 §2](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md)。
 * 日期列存 ISO-8601 字符串，时点列存 UTC 毫秒，均可直接按字典序/数值比较。
 */

@Entity(
    tableName = "boards",
    indices = [Index(value = ["start_date"], unique = true)],
)
data class BoardEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "start_date")
    val startDate: LocalDate,
    @ColumnInfo(name = "pill_count")
    val pillCount: Int,
    @ColumnInfo(name = "active_count")
    val activeCount: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Instant,
    @ColumnInfo(name = "last_planned_date")
    val lastPlannedDate: LocalDate? = null,
)

@Entity(
    tableName = "medication_logs",
    foreignKeys = [
        ForeignKey(
            entity = BoardEntity::class,
            parentColumns = ["id"],
            childColumns = ["board_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    // 自然键：同一天再次标记覆盖同一行，不新增。
    indices = [
        Index(value = ["board_id", "date"], unique = true),
        Index(value = ["date"]),
    ],
)
data class MedicationLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "board_id")
    val boardId: String,
    @ColumnInfo(name = "date")
    val date: LocalDate,
    @ColumnInfo(name = "taken_at")
    val takenAt: Instant,
    @ColumnInfo(name = "offset_minutes")
    val offsetMinutes: Int,
)

/** 仅保存明确选择的计划日，不为未服用生成实际时点。 */
@Entity(
    tableName = "not_taken_marks",
    primaryKeys = ["board_id", "date"],
    foreignKeys = [
        ForeignKey(
            entity = BoardEntity::class,
            parentColumns = ["id"],
            childColumns = ["board_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
)
data class NotTakenMarkEntity(
    @ColumnInfo(name = "board_id") val boardId: String,
    @ColumnInfo(name = "date") val date: LocalDate,
)

@Entity(
    tableName = "bleeding_periods",
    indices = [Index(value = ["start_date"])],
)
data class BleedingPeriodEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "start_date")
    val startDate: LocalDate,
    @ColumnInfo(name = "end_date")
    val endDate: LocalDate?,
)

/** 按本地日历日期唯一。区间可重叠，删除单段时不能级联删除当天的量值。 */
@Entity(tableName = "bleeding_amounts")
data class BleedingAmountEntity(
    @PrimaryKey val date: LocalDate,
    val amount: BleedingAmount,
)

/** 备注独立于出血区间和快记。诊断字符串不包含日期、正文或长度。 */
@Entity(tableName = "private_notes")
class PrivateNoteEntity(
    @PrimaryKey val date: LocalDate,
    val body: String,
) {
    override fun toString(): String = "PrivateNoteEntity([redacted])"
}

/** 常用症状独立于当天四项快记。日期与枚举名共同去重。 */
@Entity(tableName = "common_symptoms", primaryKeys = ["date", "symptom"])
class CommonSymptomEntity(
    val date: LocalDate,
    val symptom: String,
)

/** 每个选项都有一行（包括隐藏项），空表才表示沿用默认偏好。 */
@Entity(tableName = "common_symptom_preferences")
class CommonSymptomPreferenceEntity(
    @PrimaryKey val symptom: String,
    val position: Int,
    val visible: Boolean,
)

/** 只有一项全局偏好。空表沿用经期模型的默认天数，0 表示关闭。 */
@Entity(tableName = "end_check_settings")
class EndCheckSettingsEntity(
    @PrimaryKey val id: Int,
    val threshold: Int,
)

/** 仅保存下一次显示的本地日期，不改写出血区间。 */
@Entity(
    tableName = "end_check_deferrals",
    foreignKeys = [
        ForeignKey(
            entity = BleedingPeriodEntity::class,
            parentColumns = ["id"],
            childColumns = ["period_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
class EndCheckDeferralEntity(
    @PrimaryKey @ColumnInfo(name = "period_id") val periodId: String,
    @ColumnInfo(name = "next_date") val nextDate: LocalDate,
)

@Entity(tableName = "symptom_days")
data class SymptomDayEntity(
    @PrimaryKey
    @ColumnInfo(name = "date")
    val date: LocalDate,
    @ColumnInfo(name = "pain")
    val pain: PainLevel?,
    @ColumnInfo(name = "mood")
    val mood: MoodLevel?,
    @ColumnInfo(name = "energy")
    val energy: EnergyLevel?,
    @ColumnInfo(name = "sleep")
    val sleep: SleepLevel?,
)

@Entity(tableName = "focus_tags")
data class FocusTagEntity(
    @PrimaryKey val id: String,
    val name: String,
) {
    override fun toString(): String = "FocusTagEntity(…)"
}

@Entity(
    tableName = "focus_sessions",
    indices = [
        Index(value = ["date"]),
        Index(value = ["status"]),
    ],
)
data class FocusSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "date")
    val date: LocalDate,
    @ColumnInfo(name = "started_at")
    val startedAt: Instant,
    @ColumnInfo(name = "offset_minutes")
    val offsetMinutes: Int,
    @ColumnInfo(name = "ended_at")
    val endedAt: Instant?,
    @ColumnInfo(name = "active_seconds")
    val activeSeconds: Int,
    @ColumnInfo(name = "status")
    val status: FocusStatus,
    @ColumnInfo(name = "paused")
    val paused: Boolean = false,
    /** 目标时长；`null` 表示自由计时。历史行升级后为 null。 */
    @ColumnInfo(name = "target_seconds")
    val targetSeconds: Int? = null,
    @ColumnInfo(name = "boot_count")
    val bootCount: Int? = null,
    @ColumnInfo(name = "deadline_nanos")
    val deadlineNanos: Long? = null,
    /** 手动补记的 startedAt 是提交时点，归属日由用户选择，不生成计时起止钟点。 */
    @ColumnInfo(name = "manual", defaultValue = "0")
    val manual: Boolean = false,
    /** 目录由本机管理，删除目录项后无需改写历史会话。 */
    @ColumnInfo(name = "tag_id")
    val tagId: String? = null,
)

/**
 * 单例设置行（`id` 固定为 0）。
 *
 * 当前板指针与提醒、隐私设置同表，便于「清除数据」用一个事务整体复位。
 * 行不存在时各读取接口返回各自默认值。
 */
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "current_board_id")
    val currentBoardId: String? = null,
    @ColumnInfo(name = "reminder_enabled")
    val reminderEnabled: Boolean = false,
    @ColumnInfo(name = "reminder_time")
    val reminderTime: LocalTime? = null,
    @ColumnInfo(name = "show_reminder_details")
    val showReminderDetails: Boolean = false,
) {
    companion object {
        /** 单例行主键。 */
        const val SINGLETON_ID: Int = 0
    }
}
