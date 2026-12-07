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

/** 药盒是唯一业务写入方。整份变更提交成功后才发布给读取方。 */
interface PillboxStore {
    val records: StateFlow<PillboxRecords>

    /** 原子提交，失败时保留上一份记录并返回 false。 */
    fun save(records: PillboxRecords): Boolean
}

class InMemoryPillboxStore(initial: PillboxRecords = PillboxRecords()) : PillboxStore {
    private val state = MutableStateFlow(initial)
    override val records = state.asStateFlow()

    override fun save(records: PillboxRecords): Boolean {
        state.value = records
        return true
    }
}
