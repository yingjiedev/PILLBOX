package com.pillbox.core.data.store

import com.pillbox.core.model.store.StorageState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 每个模块独占一个队列。写入的是完整快照，等待中的新快照可取代旧快照。
 * 清除必须先于后续写入完成。锁内只切换任务和发布状态，锁外执行 I/O。
 */
internal class SnapshotQueue<T : Any>(
    private val empty: T,
    scope: CoroutineScope?,
    private val load: suspend () -> T,
    private val persist: suspend (T) -> Unit,
    private val clearDisk: suspend () -> Unit,
    private val onWriteError: (Throwable) -> Unit,
    private val onSaved: () -> Unit = {},
) {
    private val worker = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val snapshot = MutableStateFlow(empty)
    val records = snapshot.asStateFlow()
    private val progress = MutableStateFlow(StorageState.LOADING)
    val storageState = progress.asStateFlow()

    private class Task<T>(val failure: StorageState, val value: T? = null) {
        var failed = false
    }

    private val lock = Any()
    private var job: Job? = null
    private var barrier: Task<T>? = Task(StorageState.LOAD_FAILED)
    private var latest: Task<T>? = null
    private var restoring = false

    init { submit { } }

    suspend fun awaitLoaded() {
        storageState.first { it != StorageState.LOADING }
    }

    suspend fun awaitPendingWrites() {
        synchronized(lock) { job }?.join()
    }

    /** 冻结已保存的快照，避免导入期间有旧快照反写。提交后从同一数据库重新加载。 */
    suspend fun <R> duringRestore(block: suspend () -> R): R {
        synchronized(lock) {
            check(!restoring && progress.value == StorageState.SAVED)
            restoring = true
            progress.value = StorageState.LOADING
        }
        var committed = false
        try {
            return block().also { committed = true }
        } finally {
            submit {
                restoring = false
                if (committed) barrier = Task(StorageState.LOAD_FAILED)
            }
            if (committed) awaitLoaded()
        }
    }

    fun save(records: T): Boolean {
        submit {
            if (!progress.value.isLoaded) return false
            latest = Task(StorageState.SAVE_FAILED, records)
            publish()
            snapshot.value = records
        }
        return true
    }

    fun clear() = submit {
        check(!restoring)
        barrier = Task(StorageState.CLEAR_FAILED)
        latest = null
        publish()
        snapshot.value = empty
    }

    fun retry() = submit {
        val task = barrier ?: latest ?: return
        if (!task.failed) return
        task.failed = false
    }

    private inline fun submit(change: () -> Unit) {
        val next = synchronized(lock) {
            change()
            publish()
            if (job != null) return
            worker.launch(start = CoroutineStart.LAZY) { drain() }.also { job = it }
        }
        next.start()
    }

    private fun publish() {
        if (restoring) return
        val task = barrier ?: latest
        progress.value = when {
            task == null -> StorageState.SAVED
            task.failed -> task.failure
            task.failure == StorageState.LOAD_FAILED -> StorageState.LOADING
            else -> StorageState.PENDING
        }
    }

    // 日志或系统提醒失败不改变事务结果，也不能让后续写入失去执行者。
    private fun notifyObserver(callback: () -> Unit) {
        try {
            callback()
        } catch (cancelled: CancellationException) {
            synchronized(lock) { job = null }
            throw cancelled
        } catch (_: Exception) {
            // 不记录外部异常原文。
        }
    }

    private suspend fun drain() {
        while (true) {
            val task = synchronized(lock) {
                val next = barrier ?: latest
                if (next == null || next.failed) {
                    job = null
                    return
                }
                next
            }
            val loaded = try {
                when {
                    task.value != null -> { persist(task.value); null }
                    task.failure == StorageState.CLEAR_FAILED -> { clearDisk(); null }
                    else -> load()
                }
            } catch (cancelled: CancellationException) {
                synchronized(lock) {
                    task.failed = true
                    job = null
                    publish()
                }
                throw cancelled
            } catch (_: Exception) {
                val current = synchronized(lock) {
                    task.failed = true
                    publish()
                    task === (barrier ?: latest)
                }
                // SQL 和异常链可能含有健康记录。诊断只包含操作类型。
                if (current) notifyObserver { onWriteError(IllegalStateException(task.failure.name)) }
                continue
            }
            val saved = synchronized(lock) {
                // 清除或更晚的保存使在途操作过期，晚到的结果不得覆盖新状态。
                if (task === barrier) {
                    barrier = null
                    if (loaded != null) snapshot.value = loaded
                }
                if (task === latest) latest = null
                publish()
                progress.value == StorageState.SAVED
            }
            // 同一事件循环内 PENDING → SAVED 可能被 StateFlow 合并，排期不能依赖观察到中间态。
            if (saved) notifyObserver(onSaved)
        }
    }
}
