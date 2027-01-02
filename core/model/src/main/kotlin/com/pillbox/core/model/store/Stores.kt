package com.pillbox.core.model.store

import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.NotTakenMark
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.CommonSymptomPreferences
import com.pillbox.core.model.period.PrivateNote
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.reminder.ReminderSettings
import java.time.LocalDate

/**
 * 业务模块声明、存储层实现的窄接口。
 *
 * 语义以 [跨模块约定 §3.2](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md) 为准：
 *
 * - 所有方法都是 `suspend`：真实实现会读盘，调用方不得阻塞主线程。
 * - 范围查询只用显式 [LocalDate] 闭区间，不提供「今天」这类隐式参数。
 * - 排序、聚合与状态派生在业务模块完成，Store 只负责存取。
 * - 写接口可安全重试；自然键冲突由实现层的唯一索引与事务处理。
 */
interface PillBoardStore {

    /** 当前板指针；尚未建立药板时为 null。 */
    suspend fun currentBoard(): PillBoard?

    /** 全部药板，按起始日期倒序。 */
    suspend fun boards(): List<PillBoard>

    /** 新增或覆盖一块药板；不改变当前板指针。 */
    suspend fun upsertBoard(board: PillBoard)

    /** 移动当前板指针；换板只动指针，旧板与旧记录保留。 */
    suspend fun setCurrentBoard(boardId: String)

    /** 仅删除指定当前板之后唯一且无打卡记录的预建板。指针变化或未删除任何行时返回 false。 */
    suspend fun deletePlannedBoard(currentBoardId: String, boardId: String): Boolean
}

interface MedicationLogStore {

    /** 指定药板与归属日的记录；没有时为 null。 */
    suspend fun logOn(boardId: String, date: LocalDate): MedicationLog?

    /** 归属日落在闭区间内的记录。 */
    suspend fun logsIn(from: LocalDate, to: LocalDate): List<MedicationLog>

    /**
     * 自然键 `(boardId, date)` upsert：同日重复写入覆盖同一行。
     *
     * 返回库内实际行；该自然键已存在时保留原 [MedicationLog.id]，
     * 调用方可直接用返回值的 id 撤销，不会拿到未落库的临时 id。
     */
    suspend fun upsertLog(log: MedicationLog): MedicationLog

    /** 撤销即硬删除；该日随后回到「未记录」。 */
    suspend fun deleteLog(id: String)

    /** 主动确认的未服用日期。旧存储没有此记录，不能根据缺少服用时间反推。 */
    suspend fun notTakenMarks(): Set<NotTakenMark> = emptySet()

    /** 与同一计划日的已服用记录互斥。未实现写入的兼容存储必须明确失败。 */
    suspend fun upsertNotTaken(mark: NotTakenMark): Unit = error("当前存储不支持未服用标记")

    suspend fun deleteNotTaken(mark: NotTakenMark): Unit = error("当前存储不支持未服用标记")
}

interface BleedingPeriodStore {

    /** 与闭区间有交集的出血区间，含仍在进行（`endDate = null`）的记录。 */
    suspend fun periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod>

    /** 按 `id` upsert，同一天允许多段。 */
    suspend fun upsertPeriod(period: BleedingPeriod)

    suspend fun deletePeriod(id: String)
}

/** 同一天的多段区间共用一个量值，未填写的日期无记录。 */
interface BleedingAmountStore {

    suspend fun amountsIn(from: LocalDate, to: LocalDate): Map<LocalDate, BleedingAmount>

    suspend fun upsertAmount(date: LocalDate, amount: BleedingAmount)

    suspend fun deleteAmount(date: LocalDate)
}

interface CommonSymptomStore {
    suspend fun commonSymptoms(): Map<LocalDate, Set<CommonSymptom>>
    suspend fun setCommonSymptoms(date: LocalDate, symptoms: Set<CommonSymptom>)
    suspend fun commonPreferences(): CommonSymptomPreferences
    suspend fun setCommonPreferences(preferences: CommonSymptomPreferences)
}

interface PrivateNoteStore {

    suspend fun notesIn(from: LocalDate, to: LocalDate): Map<LocalDate, PrivateNote>

    suspend fun upsertNote(date: LocalDate, note: PrivateNote)

    suspend fun deleteNote(date: LocalDate)
}

interface SymptomDayStore {

    suspend fun symptomOn(date: LocalDate): SymptomDay?

    suspend fun symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay>

    /** 按日期覆盖该日四项；字段合并由业务模块决定。 */
    suspend fun upsertSymptom(day: SymptomDay)

    suspend fun deleteSymptom(date: LocalDate)
}

interface FocusSessionStore {

    suspend fun sessionsOn(date: LocalDate): List<FocusSession>

    /** 全部会话，按开始时间升序；启动时用于恢复运行态与跨日展示。 */
    suspend fun allSessions(): List<FocusSession>

    /**
     * 运行中或暂停中的会话；没有时为 null。
     *
     * 会话可能开始于昨天，恢复计时不能只按「今天」查。
     */
    suspend fun runningSession(): FocusSession?

    /** 按 id 写入。计时结束时记录 endedAt，手动补记以完成状态写入，不生成起止钟点。 */
    suspend fun upsertSession(session: FocusSession)

    suspend fun deleteSession(id: String)

    /** 仅清除专注会话；实现可直接按表删除，无需解码历史。 */
    suspend fun clearSessions() {
        allSessions().forEach { deleteSession(it.id) }
    }
}

interface ReminderSettingsStore {

    /** 单例设置；未设置时 `enabled = false`、`time = null`。 */
    suspend fun settings(): ReminderSettings

    suspend fun upsertSettings(settings: ReminderSettings)
}

interface PrivacySettingsStore {

    /** 单例设置；默认不展示锁屏详细内容。 */
    suspend fun settings(): PrivacySettings

    suspend fun upsertSettings(settings: PrivacySettings)
}

/**
 * 清除数据后复位模块内存状态的钩子。
 *
 * 由各业务模块声明；清除流程只回调它，不触碰界面代码。
 */
fun interface DataClearTarget {

    /** 清空本模块缓存，把摘要复位为「无记录」；不重复取消通知。 */
    fun onDataCleared()
}

/** 单模块清除保留其他模块和全局偏好，全部清除才复位全局设置。 */
enum class DataClearScope {
    MEDBOX, PERIOD, FOCUS, ALL;

    fun includes(module: DataClearScope): Boolean = this == ALL || this == module
}

/**
 * 清除本机数据的入口。
 *
 * 顺序固定为「取消通知 → 清空记录 → 复位模块」，三步都可整段重试。
 * 由界面层确认后调用。
 */
interface DataOwner {

    /** 只支持全量清除的旧实现不能把模块请求降级为清空全部。 */
    suspend fun clear(scope: DataClearScope) {
        require(scope == DataClearScope.ALL) { "此实现不支持按模块清除" }
        clearAll()
    }

    /** 清除全部本机健康记录、设置与已排期通知。失败时抛出，可直接重试。 */
    suspend fun clearAll()
}
