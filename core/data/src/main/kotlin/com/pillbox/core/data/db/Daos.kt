package com.pillbox.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import java.time.LocalDate
import java.time.LocalTime

@Dao
interface BoardDao {

    @Query("SELECT * FROM boards ORDER BY start_date DESC")
    suspend fun all(): List<BoardEntity>

    @Query("SELECT * FROM boards WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): BoardEntity?

    /** 当前板：一次查询完成指针与药板的关联，避免两次查询之间被清除。 */
    @Query(
        """
        SELECT b.* FROM boards b
        INNER JOIN app_settings s ON s.current_board_id = b.id
        WHERE s.id = 0
        LIMIT 1
        """,
    )
    suspend fun current(): BoardEntity?

    /**
     * 按主键 upsert，而不是 `REPLACE`。
     *
     * `REPLACE` 遇到起始日唯一索引时会静默删除旧板并插入新板；
     * 这里改成插入/更新，起始日冲突会作为约束错误抛出，由药盒拒绝并提示调整。
     */
    @Transaction
    suspend fun put(board: BoardEntity) {
        if (byId(board.id) == null) insert(board) else update(board)
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(board: BoardEntity)

    @Update
    suspend fun update(board: BoardEntity)

    /** 在同一条删除语句中核对原指针、唯一后继与全部记录（包括日期异常的旧记录）。 */
    @Query(
        """
        DELETE FROM boards
        WHERE id = :boardId AND start_date > :currentEnd
          AND NOT EXISTS (SELECT 1 FROM medication_logs WHERE board_id = :boardId)
          AND NOT EXISTS (SELECT 1 FROM not_taken_marks WHERE board_id = :boardId)
          AND EXISTS (
              SELECT 1 FROM boards c JOIN app_settings s ON c.id = s.current_board_id
              WHERE s.id = 0 AND c.id = :currentBoardId AND c.start_date < boards.start_date
                AND NOT EXISTS (
                    SELECT 1 FROM boards b WHERE b.start_date > c.start_date AND b.id != :boardId
                )
          )
        """,
    )
    suspend fun deletePlannedBoard(currentBoardId: String, currentEnd: LocalDate, boardId: String): Int
}

@Dao
interface MedicationLogDao {

    @Query("SELECT * FROM medication_logs WHERE board_id = :boardId AND date = :date LIMIT 1")
    suspend fun onDate(boardId: String, date: LocalDate): MedicationLogEntity?

    @Query("SELECT * FROM medication_logs WHERE date BETWEEN :from AND :to ORDER BY date, taken_at")
    suspend fun inRange(from: LocalDate, to: LocalDate): List<MedicationLogEntity>

    /** 唯一索引 `(board_id, date)` 让同日重复写入替换同一行。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(log: MedicationLogEntity)

    /**
     * 按自然键写入并保留已有记录的 id。
     *
     * `REPLACE` 命中唯一索引时会删旧行插新行；若直接用新 id，调用方拿不到
     * 库内真实 id，随后按 id 撤销会静默失败。这里在同一事务内先读旧行。
     */
    @Transaction
    suspend fun putKeepingId(log: MedicationLogEntity): MedicationLogEntity {
        deleteNotTaken(log.boardId, log.date)
        val existing = onDate(log.boardId, log.date)
        val stable = if (existing != null) log.copy(id = existing.id) else log
        put(stable)
        return stable
    }

    @Query("DELETE FROM medication_logs WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM not_taken_marks ORDER BY board_id, date")
    suspend fun allNotTaken(): List<NotTakenMarkEntity>

    @Query("DELETE FROM not_taken_marks WHERE board_id = :boardId AND date = :date")
    suspend fun deleteNotTaken(boardId: String, date: LocalDate)

    @Query("DELETE FROM medication_logs WHERE board_id = :boardId AND date = :date")
    suspend fun deleteOnDate(boardId: String, date: LocalDate)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNotTaken(mark: NotTakenMarkEntity)

    @Transaction
    suspend fun putNotTaken(mark: NotTakenMarkEntity) {
        deleteOnDate(mark.boardId, mark.date)
        insertNotTaken(mark)
    }
}

@Dao
interface BleedingPeriodDao {

    @Query(
        """
        SELECT * FROM bleeding_periods
        WHERE start_date <= :to AND (end_date IS NULL OR end_date >= :from)
        ORDER BY start_date
        """,
    )
    suspend fun overlapping(from: LocalDate, to: LocalDate): List<BleedingPeriodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(period: BleedingPeriodEntity)

    @Query("DELETE FROM bleeding_periods WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface BleedingAmountDao {

    @Query("SELECT * FROM bleeding_amounts WHERE date BETWEEN :from AND :to ORDER BY date")
    suspend fun inRange(from: LocalDate, to: LocalDate): List<BleedingAmountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: BleedingAmountEntity)

    @Query("DELETE FROM bleeding_amounts WHERE date = :date")
    suspend fun delete(date: LocalDate)
}

@Dao
interface PrivateNoteDao {

    @Query("SELECT * FROM private_notes WHERE date BETWEEN :from AND :to ORDER BY date")
    suspend fun inRange(from: LocalDate, to: LocalDate): List<PrivateNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(note: PrivateNoteEntity)

    @Query("DELETE FROM private_notes WHERE date = :date")
    suspend fun delete(date: LocalDate)
}

@Dao
interface CommonSymptomDao {

    @Query("SELECT * FROM common_symptoms ORDER BY date, symptom")
    suspend fun all(): List<CommonSymptomEntity>

    @Query("DELETE FROM common_symptoms WHERE date = :date")
    suspend fun deleteDay(date: LocalDate)

    @Insert
    suspend fun insertDay(entries: List<CommonSymptomEntity>)

    @Query("SELECT * FROM common_symptom_preferences ORDER BY position")
    suspend fun preferences(): List<CommonSymptomPreferenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPreferences(entries: List<CommonSymptomPreferenceEntity>)
}

@Dao
interface EndCheckDao {
    @Query("SELECT threshold FROM end_check_settings WHERE id = 0")
    suspend fun threshold(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSettings(settings: EndCheckSettingsEntity)

    @Query("SELECT * FROM end_check_deferrals")
    suspend fun deferrals(): List<EndCheckDeferralEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDeferral(entry: EndCheckDeferralEntity)

    @Query("DELETE FROM end_check_deferrals WHERE period_id = :periodId")
    suspend fun deleteDeferral(periodId: String)
}

@Dao
interface SymptomDayDao {

    @Query("SELECT * FROM symptom_days WHERE date = :date LIMIT 1")
    suspend fun onDate(date: LocalDate): SymptomDayEntity?

    @Query("SELECT * FROM symptom_days WHERE date BETWEEN :from AND :to ORDER BY date")
    suspend fun inRange(from: LocalDate, to: LocalDate): List<SymptomDayEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(day: SymptomDayEntity)

    @Query("DELETE FROM symptom_days WHERE date = :date")
    suspend fun delete(date: LocalDate)
}

@Dao
abstract class FocusTagDao {
    @Query("SELECT * FROM focus_tags ORDER BY rowid")
    abstract suspend fun all(): List<FocusTagEntity>

    @Query("DELETE FROM focus_tags")
    protected abstract suspend fun deleteAll()

    @Insert
    protected abstract suspend fun insertAll(tags: List<FocusTagEntity>)

    /** 允许空目录。若标识重复或写入中断，保留此前的完整目录。 */
    @Transaction
    open suspend fun replaceAll(tags: List<FocusTagEntity>) {
        deleteAll()
        if (tags.isNotEmpty()) insertAll(tags)
    }
}

@Dao
interface FocusSessionDao {

    @Query("SELECT * FROM focus_sessions WHERE date = :date ORDER BY started_at")
    suspend fun onDate(date: LocalDate): List<FocusSessionEntity>

    /** 全部会话，按开始时间升序；启动时用于恢复运行态与今日/跨日展示。 */
    @Query("SELECT * FROM focus_sessions ORDER BY started_at")
    suspend fun all(): List<FocusSessionEntity>

    /**
     * 运行中会话（含暂停中）可能开始于昨天，恢复时不能只查今天。
     *
     * 状态名由调用方传入枚举名，避免 SQL 里硬编码后枚举改名导致静默查空。
     */
    @Query("SELECT * FROM focus_sessions WHERE status = :status ORDER BY started_at DESC LIMIT 1")
    suspend fun latestWithStatus(status: String): FocusSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(session: FocusSessionEntity)

    @Query("DELETE FROM focus_sessions WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SettingsDao {

    @Query("SELECT * FROM app_settings WHERE id = 0 LIMIT 1")
    suspend fun current(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(settings: AppSettingsEntity)

    /** 只改一个字段，避免提醒与隐私设置互相覆盖。 */
    @Transaction
    suspend fun updateReminder(enabled: Boolean, time: LocalTime?) {
        val updated = (current() ?: AppSettingsEntity()).copy(
            reminderEnabled = enabled,
            reminderTime = time,
        )
        put(updated)
    }

    @Transaction
    suspend fun updateShowReminderDetails(show: Boolean) {
        val updated = (current() ?: AppSettingsEntity()).copy(showReminderDetails = show)
        put(updated)
    }

    @Transaction
    suspend fun updateCurrentBoard(boardId: String) {
        val updated = (current() ?: AppSettingsEntity()).copy(currentBoardId = boardId)
        put(updated)
    }
}

/** 只读已保存的记录数，不把内容或时间传给清除页。 */
data class ClearCounts(
    val boards: Int,
    val medication: Int,
    val periods: Int,
    val symptomDays: Int,
    val notes: Int,
    val sessions: Int,
)

/**
 * 清除数据。
 *
 * 单个事务内清空业务表与设置；任一步失败回滚，可直接重试。
 * 先清子表再清药板，避免外键约束阻止删除。
 */
@Dao
interface MaintenanceDao {
    @Query(
        """SELECT
            (SELECT COUNT(*) FROM boards) AS boards,
            (SELECT COUNT(*) FROM medication_logs) + (SELECT COUNT(*) FROM not_taken_marks) AS medication,
            (SELECT COUNT(*) FROM bleeding_periods) AS periods,
            (SELECT COUNT(*) FROM (SELECT date FROM symptom_days UNION SELECT date FROM common_symptoms)) AS symptomDays,
            (SELECT COUNT(*) FROM private_notes) AS notes,
            (SELECT COUNT(*) FROM focus_sessions) AS sessions""",
    )
    suspend fun clearCounts(): ClearCounts

    @Query("DELETE FROM not_taken_marks")
    suspend fun deleteNotTakenMarks()

    @Query("DELETE FROM medication_logs")
    suspend fun deleteMedicationLogs()

    @Query("DELETE FROM focus_sessions")
    suspend fun deleteFocusSessions()

    @Query("DELETE FROM focus_tags")
    suspend fun deleteFocusTags()

    @Query(INSERT_DEFAULT_FOCUS_TAGS)
    suspend fun insertDefaultFocusTags()

    /** 清除模块时重置目录。清理队列里迟到的会话写入时仅调用 deleteFocusSessions。 */
    @Transaction
    suspend fun clearFocusData() {
        deleteFocusSessions()
        deleteFocusTags()
        insertDefaultFocusTags()
    }

    @Query("DELETE FROM symptom_days")
    suspend fun deleteSymptomDays()

    @Query("DELETE FROM bleeding_periods")
    suspend fun deleteBleedingPeriods()

    @Query("DELETE FROM bleeding_amounts")
    suspend fun deleteBleedingAmounts()

    @Query("DELETE FROM private_notes")
    suspend fun deletePrivateNotes()

    @Query("DELETE FROM common_symptoms")
    suspend fun deleteCommonSymptoms()

    @Query("DELETE FROM common_symptom_preferences")
    suspend fun deleteCommonPreferences()

    @Query("DELETE FROM end_check_settings")
    suspend fun deleteEndCheckSettings()

    @Query("DELETE FROM end_check_deferrals")
    suspend fun deleteEndCheckDeferrals()

    @Query("DELETE FROM boards")
    suspend fun deleteBoards()

    @Query("UPDATE app_settings SET current_board_id = NULL, reminder_enabled = 0, reminder_time = NULL")
    suspend fun resetMedicationSettings()

    /** 完成全局清除后，药盒写队列只清理本模块晚到的旧写入。 */
    @Transaction
    suspend fun clearMedicationData() {
        deleteNotTakenMarks()
        deleteMedicationLogs()
        resetMedicationSettings()
        deleteBoards()
    }

    @Query("DELETE FROM app_settings")
    suspend fun deleteSettings()

    @Transaction
    suspend fun clearAll() {
        deleteNotTakenMarks()
        deleteMedicationLogs()
        clearFocusData()
        clearPeriodData()
        deleteBoards()
        deleteSettings()
    }

    /**
     * 只清空经期相关记录。
     *
     * 经期模块的写队列与其他模块独立，清除自己的数据时不影响服药与专注记录。
     */
    @Transaction
    suspend fun clearPeriodData() {
        deleteEndCheckDeferrals()
        deleteEndCheckSettings()
        deleteCommonSymptoms()
        deleteCommonPreferences()
        deletePrivateNotes()
        deleteSymptomDays()
        deleteBleedingAmounts()
        deleteBleedingPeriods()
    }
}
