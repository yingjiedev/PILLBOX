package com.pillbox.core.model.reminder

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.PillboxStore
import com.pillbox.core.model.store.StorageState
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提醒协调器的业务规则。
 *
 * 覆盖 [跨模块约定](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md) §4.3：
 * 排期窗口、已完成日期、时区变化与重排幂等。
 */
class ReminderCoordinatorTest {

    private val clock = TestClock(
        instant = Instant.parse("2026-12-07T01:30:00Z"),
        zone = ZoneId.of("Asia/Shanghai"),
    )
    private val scheduler = RecordingScheduler()
    private val store = InMemoryPillboxStore()
    private var refreshCount = 0
    private val service = PillboxService(clock, store) { refreshCount++ }
    private val coordinator = ReminderCoordinator(clock, scheduler, service)

    @Test
    fun `未知或未保存的计划不会撤销已有提醒`() {
        val progress = MutableStateFlow(StorageState.LOAD_FAILED)
        val recovering = object : PillboxStore by store {
            override val storageState = progress
            override val isLoaded get() = progress.value.isLoaded
        }
        val medication = PillboxService(clock, recovering)
        val control = ReminderCoordinator(clock, scheduler, medication)
        val today = clock.today()
        assertEquals(WriteResult.Error(WriteResult.Reason.WRITE_FAILED), medication.createBoard(today, 1))
        assertEquals(WriteResult.Error(WriteResult.Reason.WRITE_FAILED), medication.undo(today))
        control.refresh()
        progress.value = StorageState.PENDING
        control.refresh()
        progress.value = StorageState.SAVE_FAILED
        control.refresh()
        assertEquals(0, scheduler.cancelAllCount)
        givenBoard()
        givenReminderTime(LocalTime.of(21, 0))
        progress.value = StorageState.SAVED
        control.refresh()
        assertEquals(7, scheduler.lastPlan?.dates?.size)
    }

    @Test
    fun `没有药板时取消全部排期`() {
        coordinator.refresh()

        assertEquals(1, scheduler.cancelAllCount)
        assertNull(scheduler.lastPlan)
    }

    @Test
    fun `没有设置提醒时间时取消全部排期`() {
        givenBoard()

        coordinator.refresh()

        assertEquals(1, scheduler.cancelAllCount)
        assertNull(scheduler.lastPlan)
    }

    @Test
    fun `开启提醒后按窗口排期且不超过窗口天数`() {
        givenBoard()
        givenReminderTime(LocalTime.of(21, 0))

        coordinator.refresh()

        val plan = requireNotNull(scheduler.lastPlan)
        assertEquals(LocalTime.of(21, 0), plan.time)
        assertEquals(7, plan.dates.size)
        assertEquals(LocalDate.of(2026, 12, 7), plan.dates.first())
        assertEquals(LocalDate.of(2026, 12, 13), plan.dates.last())
    }

    @Test
    fun `触发时刻已过的今天仍留在计划里`() {
        givenBoard()
        givenReminderTime(LocalTime.of(21, 0))
        clock.instant = Instant.parse("2026-12-07T14:00:00Z") // 当地 22:00

        coordinator.refresh()

        val plan = requireNotNull(scheduler.lastPlan)
        // 平台层会跳过触发时刻已过的闹钟，但今天必须留在计划内：
        // 否则排期差集会把它当成「计划被移除」并撤掉当天已经发出的通知。
        assertEquals(LocalDate.of(2026, 12, 7), plan.dates.first())
        assertEquals(7, plan.dates.size)
    }

    @Test
    fun `已服用的日期不再排期`() {
        givenBoard()
        givenReminderTime(LocalTime.of(21, 0))
        service.markTaken(LocalDate.of(2026, 12, 7)).value()

        coordinator.refresh()

        val plan = requireNotNull(scheduler.lastPlan)
        assertTrue(LocalDate.of(2026, 12, 7) !in plan.dates)
        assertEquals(LocalDate.of(2026, 12, 8), plan.dates.first())
    }

    @Test
    fun `重排幂等且不会重复排期`() {
        givenBoard()
        givenReminderTime(LocalTime.of(21, 0))

        coordinator.refresh()
        val first = scheduler.lastPlan
        coordinator.refresh()
        val second = scheduler.lastPlan

        assertEquals(first, second)
        assertEquals(2, scheduler.scheduleCount)
        assertEquals(0, scheduler.cancelAllCount)
    }

    @Test
    fun `时区变化后按新的本地日期重排`() {
        givenBoard()
        givenReminderTime(LocalTime.of(21, 0))
        coordinator.refresh()
        val before = requireNotNull(scheduler.lastPlan)

        // 同一时点落到纽约时区时，本地日期是 12-06。
        clock.zone = ZoneId.of("America/New_York")
        coordinator.refresh()
        val after = requireNotNull(scheduler.lastPlan)

        assertEquals(LocalDate.of(2026, 12, 7), before.dates.first())
        assertEquals(LocalDate.of(2026, 12, 6), after.dates.first())
    }

    @Test
    fun `清除数据后取消全部排期`() {
        givenBoard()
        givenReminderTime(LocalTime.of(21, 0))
        coordinator.refresh()

        service.onDataCleared()
        coordinator.refresh()

        assertEquals(1, scheduler.cancelAllCount)
        assertNull(scheduler.lastPlan)
    }

    private fun givenBoard() {
        service.createBoard(LocalDate.of(2026, 12, 7), 13).value()
    }

    private fun givenReminderTime(time: LocalTime) {
        service.updateReminder(enabled = true, time = time).value()
    }
}

/** 可读写的测试时钟。 */
private class TestClock(
    var instant: Instant,
    var zone: ZoneId,
) : Clock {
    override fun now(): Instant = instant
    override fun zone(): ZoneId = zone
}

/** 记录排期与取消调用的假调度器。 */
private class RecordingScheduler : ReminderScheduler {
    var lastPlan: ReminderPlan? = null
        private set
    var scheduleCount: Int = 0
        private set
    var cancelAllCount: Int = 0
        private set

    override fun schedule(plan: ReminderPlan) {
        scheduleCount++
        lastPlan = plan
    }

    override fun cancelAll() {
        cancelAllCount++
        lastPlan = null
    }

    override fun permissionState(): PermissionState = PermissionState.GRANTED

    override fun requestPermission(callback: (PermissionState) -> Unit) = callback(PermissionState.GRANTED)
}

private fun <T> WriteResult<T>.value(): T = (this as WriteResult.Ok).value
