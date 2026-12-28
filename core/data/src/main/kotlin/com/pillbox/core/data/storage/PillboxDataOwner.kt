package com.pillbox.core.data.storage

import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.model.store.DataClearTarget
import com.pillbox.core.model.store.DataOwner
import kotlin.coroutines.cancellation.CancellationException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 数据已清空，但部分模块的内存摘要复位失败。
 *
 * 与「清除失败、数据未动」区分开：此时记录与设置已删除，可直接重试复位流程。
 */
class DataResetFailedException(
    val failures: List<Throwable>,
) : Exception("数据已清除，但模块摘要复位失败") {
    init {
        failures.forEach(::addSuppressed)
    }
}

/**
 * 清空本机业务记录。
 *
 * 由存储层实现，测试可替换为内存实现，验证清除顺序与重试。
 */
interface BusinessDataCleaner {

    /** 单事务清空全部业务记录与设置。 */
    suspend fun clearAll()
}

/**
 * 清除数据流程（跨模块约定 §3.4）。
 *
 * 顺序固定：先取消全部通知，再单事务清空记录，最后回调各模块复位内存缓存。
 * 任一步失败时整个流程可重跑：取消通知与清空记录都幂等，模块钩子只复位状态。
 */
class PillboxDataOwner(
    private val cleaner: BusinessDataCleaner,
    private val reminderScheduler: ReminderScheduler,
    private val clearScope: suspend (suspend () -> Unit) -> Unit = { clear -> clear() },
) : DataOwner {

    private val targets = CopyOnWriteArrayList<DataClearTarget>()

    /** 注册模块复位钩子；重复注册同一实例不追加。 */
    fun register(target: DataClearTarget) {
        if (!targets.contains(target)) targets += target
    }

    /** 注销钩子；页面离开时调用。 */
    fun unregister(target: DataClearTarget) {
        targets.remove(target)
    }

    override suspend fun clearAll() = clearScope { clearData() }

    private suspend fun clearData() {
        // 数据库事务挂起期间页面可能销毁，仍需复位发起清除时的模块。
        val registered = targets.toList()
        // 1. 先取消通知，避免清除后仍收到旧提醒。
        reminderScheduler.cancelAll()
        // 2. 单事务清空记录与设置；失败则旧数据保持不变。
        cleaner.clearAll()
        // 3. 复位各模块缓存与摘要；单个模块失败不影响其余模块。
        val failures = mutableListOf<Throwable>()
        registered.forEach { target ->
            try {
                target.onDataCleared()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += e
            }
        }
        if (failures.isNotEmpty()) throw DataResetFailedException(failures)
    }
}
