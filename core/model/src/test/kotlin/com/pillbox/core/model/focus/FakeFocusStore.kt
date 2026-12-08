package com.pillbox.core.model.focus

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 内存态专注存储，模拟真实实现的快照语义。
 *
 * 供专注模块的多个测试文件共用，避免各写一份后出现行为差异。
 */
class FakeFocusStore(
    initial: List<FocusSession> = emptyList(),
    override val isLoaded: Boolean = true,
) : FocusStore {

    private val state = MutableStateFlow(initial)

    override val sessions: StateFlow<List<FocusSession>> = state.asStateFlow()

    override suspend fun awaitLoaded() = Unit

    override fun save(session: FocusSession) {
        state.update { all ->
            (all.filterNot { it.id == session.id } + session).sortedBy { it.startedAt }
        }
    }

    override fun delete(id: String) {
        state.update { all -> all.filterNot { it.id == id } }
    }

    override fun clear() {
        state.value = emptyList()
    }
}
