package com.pillbox.core.model.medbox

import com.pillbox.core.model.reminder.ReminderSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PillboxRecords(
    val boards: List<PillBoard> = emptyList(),
    val currentBoardId: String? = null,
    val logs: List<MedicationLog> = emptyList(),
    val reminderSettings: ReminderSettings = ReminderSettings(enabled = false, time = null),
)

/** 药盒是唯一业务写入方。实现可先发布内存快照、再异步落库；读取方只看这份快照。 */
interface PillboxStore {
    val records: StateFlow<PillboxRecords>

    /** 提交一份新快照；返回 false 表示未能接受，调用方保留上一份记录。 */
    fun save(records: PillboxRecords): Boolean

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
