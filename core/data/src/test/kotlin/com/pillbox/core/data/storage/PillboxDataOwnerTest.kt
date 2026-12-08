package com.pillbox.core.data.storage

import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.model.store.DataClearTarget
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 清除顺序固定为「取消通知 → 清空记录 → 复位模块」，失败后可整段重试。
 */
class PillboxDataOwnerTest {

    private val events = mutableListOf<String>()

    private val scheduler = object : ReminderScheduler {
        override fun schedule(plan: ReminderPlan) = Unit

        override fun cancelAll() {
            events += "cancel"
        }

        override fun permissionState(): PermissionState = PermissionState.GRANTED

        override fun requestPermission(callback: (PermissionState) -> Unit) =
            callback(PermissionState.GRANTED)
    }

    private val cleaner = object : BusinessDataCleaner {
        var fail = false

        override suspend fun clearAll() {
            events += "clear"
            if (fail) error("数据库忙碌")
        }
    }

    @Test
    fun `清除按取消通知、清空记录、复位模块的顺序执行`() = runTest {
        val owner = PillboxDataOwner(cleaner, scheduler)
        var resets = 0
        owner.register(DataClearTarget { resets++ })

        owner.clearAll()

        assertEquals(listOf("cancel", "clear"), events)
        assertEquals(1, resets)
    }

    @Test
    fun `清空记录失败时不复位模块，重试后完成`() = runTest {
        val owner = PillboxDataOwner(cleaner, scheduler)
        var resets = 0
        owner.register(DataClearTarget { resets++ })

        cleaner.fail = true
        runCatching { owner.clearAll() }
        assertEquals(0, resets)

        cleaner.fail = false
        owner.clearAll()

        assertEquals(listOf("cancel", "clear", "cancel", "clear"), events)
        assertEquals(1, resets)
    }

    @Test
    fun `注销后的模块不再收到复位回调`() = runTest {
        val owner = PillboxDataOwner(cleaner, scheduler)
        var resets = 0
        val target = DataClearTarget { resets++ }
        owner.register(target)
        owner.register(target)
        owner.unregister(target)

        owner.clearAll()

        assertEquals(0, resets)
    }

    @Test
    fun `单个模块复位失败不影响其余模块并报告已清除但复位失败`() = runTest {
        val owner = PillboxDataOwner(cleaner, scheduler)
        var laterResets = 0
        owner.register(DataClearTarget { error("模块缓存异常") })
        owner.register(DataClearTarget { laterResets++ })

        val error = runCatching { owner.clearAll() }.exceptionOrNull()

        assertEquals(1, laterResets)
        assertTrue(error is DataResetFailedException)
        assertEquals(1, (error as DataResetFailedException).failures.size)
    }
}
