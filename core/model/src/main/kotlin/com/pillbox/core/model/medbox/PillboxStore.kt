package com.pillbox.core.model.medbox

import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.store.RecoverableStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PillboxRecords(
    val boards: List<PillBoard> = emptyList(),
    val currentBoardId: String? = null,
    val logs: List<MedicationLog> = emptyList(),
    val reminderSettings: ReminderSettings = ReminderSettings(enabled = false, time = null),
    val notTaken: Set<NotTakenMark> = emptySet(),
) {
    /** 计划变更、冲突检查和排期都需要同时考虑两种明确记录。 */
    internal val dayRecords: Sequence<PillDayRecord> get() = logs.asSequence() + notTaken.asSequence()
}

/** 药盒是唯一业务写入方。实现可先发布内存快照、再异步落库；读取方只看这份快照。 */
interface PillboxStore : RecoverableStore {
    val records: StateFlow<PillboxRecords>

    /** 提交一份新快照；返回 false 表示未能接受，调用方保留上一份记录。 */
    fun save(records: PillboxRecords): Boolean

    /**
     * 等待首次加载完成。
     *
     * 真实存储异步读盘，进程刚起来时快照可能还是空的；
     * 需要确定内容的调用方（例如重排提醒）先等它返回。
     */
    override suspend fun awaitLoaded() = Unit

    /** 清除数据后复位内存快照；持久化清理由存储层负责。 */
    fun clear() {
        save(PillboxRecords())
    }
}

class InMemoryPillboxStore(initial: PillboxRecords = PillboxRecords()) : PillboxStore {
    private val state = MutableStateFlow(initial)
    override val records = state.asStateFlow()

    override fun save(records: PillboxRecords): Boolean {
        state.value = records
        return true
    }
}
