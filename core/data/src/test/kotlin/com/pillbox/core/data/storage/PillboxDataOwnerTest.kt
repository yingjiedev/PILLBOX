package com.pillbox.core.data.storage

import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.model.store.DataClearScope
import com.pillbox.core.model.store.DataClearScope.ALL
import com.pillbox.core.model.store.DataClearScope.FOCUS
import com.pillbox.core.model.store.DataClearScope.MEDBOX
import com.pillbox.core.model.store.DataClearScope.PERIOD
import com.pillbox.core.model.store.DataClearTarget
import com.pillbox.core.model.store.DataOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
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
        override fun schedule(plan: ReminderPlan) = plan

        override fun cancelAll() {
            events += "cancel"
        }

        override fun permissionState(): PermissionState = PermissionState.GRANTED

        override fun requestPermission(callback: (PermissionState) -> Unit) =
            callback(PermissionState.GRANTED)
    }

    private val cleaner = object : BusinessDataCleaner {
        var fail = false

        override suspend fun clear(scope: DataClearScope) {
            events += if (scope == ALL) "clear" else "clear:$scope"
            if (fail) error("数据库忙碌")
        }
    }

    @Test
    fun scopedResetOnlyAffectsSelectedModuleAndAllStillCallsSharedTargetsOnce() = runTest {
        val owner = PillboxDataOwner(cleaner, scheduler) { scope, action ->
            events += "begin:$scope"
            action()
            events += "end:$scope"
        }
        owner.register(MEDBOX, DataClearTarget { events += "medbox" })
        owner.register(PERIOD, DataClearTarget { events += "period" })
        owner.register(FOCUS, DataClearTarget { events += "focus" })
        owner.register(DataClearTarget { events += "global" })
        val shared = DataClearTarget { events += "shared" }
        for (scope in listOf(MEDBOX, PERIOD, FOCUS)) repeat(2) { owner.register(scope, shared) }
        owner.clear(MEDBOX)
        assertEquals(listOf("begin:MEDBOX", "cancel", "clear:MEDBOX", "medbox", "shared", "end:MEDBOX"), events)
        events.clear()
        owner.clear(PERIOD)
        assertEquals(listOf("begin:PERIOD", "clear:PERIOD", "period", "shared", "end:PERIOD"), events)
        events.clear()
        owner.clear(FOCUS)
        assertEquals(listOf("begin:FOCUS", "clear:FOCUS", "focus", "shared", "end:FOCUS"), events)
        events.clear()
        owner.clearAll()
        assertEquals(listOf("begin:ALL", "cancel", "clear", "medbox", "period", "focus", "global", "shared", "end:ALL"), events)
        events.clear()
        owner.unregister(shared)
        owner.clear(ALL)
        assertEquals(listOf("begin:ALL", "cancel", "clear", "medbox", "period", "focus", "global", "end:ALL"), events)
    }

    @Test
    fun failedScopedClearDoesNotRunResetOrEscalateToFullClear() = runTest {
        val owner = PillboxDataOwner(cleaner, scheduler)
        owner.register(FOCUS, DataClearTarget { events += "focus" })
        owner.register(DataClearTarget { events += "global" })
        cleaner.fail = true
        assertTrue(runCatching { owner.clear(FOCUS) }.isFailure)
        assertEquals(listOf("clear:FOCUS"), events)
        cleaner.fail = false
        owner.clear(FOCUS)
        assertEquals(listOf("clear:FOCUS", "clear:FOCUS", "focus"), events)

        val legacy = object : DataOwner {
            override suspend fun clearAll() { events += "old" }
        }
        events.clear()
        assertTrue(runCatching { legacy.clear(PERIOD) }.isFailure)
        assertTrue(events.isEmpty())
        legacy.clear(ALL)
        assertEquals(listOf("old"), events)
    }

    @Test
    fun concurrentRequestsWaitForResetAndDisposingThePageDoesNotSkipItsCallback() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val owner = PillboxDataOwner(BusinessDataCleaner { scope ->
            events += "begin:$scope"
            if (scope == PERIOD) {
                entered.complete(Unit)
                release.await()
            }
            events += "end:$scope"
        }, scheduler)
        val reset = DataClearTarget { events += "reset" }
        owner.register(PERIOD, reset)
        val first = launch { owner.clear(PERIOD) }
        entered.await()
        owner.unregister(reset)
        val queued = CompletableDeferred<Unit>()
        val second = launch {
            queued.complete(Unit)
            owner.clear(FOCUS)
        }
        queued.await()
        first.cancel()
        release.complete(Unit)
        first.join()
        second.join()
        assertEquals(listOf("begin:PERIOD", "end:PERIOD", "reset", "begin:FOCUS", "end:FOCUS"), events)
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
