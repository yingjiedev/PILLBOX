package com.pillbox.core.data.storage

import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.model.store.DataClearScope
import com.pillbox.core.model.store.DataClearTarget
import com.pillbox.core.model.store.DataOwner
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
fun interface BusinessDataCleaner {

    /** 在一个事务中清空指定范围。 */
    suspend fun clear(scope: DataClearScope)
}

/**
 * 清除数据流程（跨模块约定 §3.4）。
 *
 * 顺序固定：先取消选中范围的通知，再单事务清空记录，最后回调对应模块复位内存缓存。
 * 任一步失败时整个流程可重跑：取消通知与清空记录都幂等，模块钩子只复位状态。
 */
class PillboxDataOwner(
    private val cleaner: BusinessDataCleaner,
    private val reminderScheduler: ReminderScheduler,
    private val clearScope: suspend (DataClearScope, suspend () -> Unit) -> Unit = { _, clear -> clear() },
) : DataOwner {

    private data class Registration(val scope: DataClearScope, val target: DataClearTarget)

    private val targets = CopyOnWriteArrayList<Registration>()
    private val clearLock = Mutex()

    /** 不指定模块的钩子只参加全量清除。 */
    fun register(target: DataClearTarget) = register(DataClearScope.ALL, target)

    /** 模块钩子也参加全量清除，同一钩子跨范围注册仍然只调用一次。 */
    fun register(scope: DataClearScope, target: DataClearTarget) {
        targets.addIfAbsent(Registration(scope, target))
    }

    /** 注销钩子；页面离开时调用。 */
    fun unregister(target: DataClearTarget) {
        targets.removeIf { it.target == target }
    }

    override suspend fun clearAll() = clear(DataClearScope.ALL)

    override suspend fun clear(scope: DataClearScope) {
        // 页面可能在排队或事务挂起期间销毁，仍需复位发起清除时的模块。
        val registered = targets.filter { scope.includes(it.scope) }.map { it.target }.distinct()
        clearLock.withLock {
            // 事务提交后即使页面退出也必须让在途旧写入经过模块原有的清除屏障。
            withContext(NonCancellable) {
                clearScope(scope) {
                    if (scope.includes(DataClearScope.MEDBOX)) reminderScheduler.cancelAll()
                    cleaner.clear(scope)
                    reset(registered)
                }
            }
        }
    }

    private fun reset(registered: List<DataClearTarget>) {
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
