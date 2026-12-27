package com.pillbox.core.model.store

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 快照可用与已持久化是两个不同的条件。内存实现始终同步完成。 */
enum class StorageState {
    LOADING, LOAD_FAILED, PENDING, SAVED, SAVE_FAILED, CLEAR_FAILED;

    val isLoaded: Boolean get() = this != LOADING && this != LOAD_FAILED
}

internal val savedState = MutableStateFlow(StorageState.SAVED).asStateFlow()

interface RecoverableStore {
    val storageState: StateFlow<StorageState> get() = savedState
    val isLoaded: Boolean get() = storageState.value.isLoaded
    fun retry() = Unit
    suspend fun awaitLoaded() = Unit
}
