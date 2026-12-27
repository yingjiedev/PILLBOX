package com.pillbox.core.model.period

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.MedicationStatus
import com.pillbox.core.model.store.StorageState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 估算的接入与重算。
 *
 * 对应 Issue #11 的验收条件：
 * 验证补录、删除记录和服药计划变化后的重算；
 * 服药期间以记录为主，不由日历推断排卵或生育窗口。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PeriodEstimateServiceTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 7)
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 可切换服药状态的假端口。 */
    private class FakeMedicationStatus : MedicationStatus {
        private val count = MutableStateFlow(0)
        var onMedication: Boolean = false

        override val version: Flow<Int> = count
        override val storageState = MutableStateFlow(StorageState.SAVED)

        override fun isOnMedication(date: LocalDate): Boolean {
            check(storageState.value.isLoaded)
            return onMedication
        }

        /** 模拟服药计划变化。 */
        fun change(onMedication: Boolean) {
            this.onMedication = onMedication
            count.value = count.value + 1
        }
    }

    /** 三次周期长度均为 28 天的历史记录。 */
    private fun stableHistory(): List<BleedingPeriod> = listOf(
        BleedingPeriod("bl_1", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 5)),
        BleedingPeriod("bl_2", LocalDate.of(2026, 9, 29), LocalDate.of(2026, 10, 3)),
        BleedingPeriod("bl_3", LocalDate.of(2026, 10, 27), LocalDate.of(2026, 10, 31)),
        BleedingPeriod("bl_4", LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 28)),
    )

    private fun service(
        periods: List<BleedingPeriod> = emptyList(),
        medication: MedicationStatus? = null,
    ): PeriodService = PeriodService(
        clock = FixedClock(Instant.parse("2026-12-07T09:30:00+08:00"), zone),
        store = InMemoryPeriodStore(PeriodRecords(periods = periods)),
        medication = medication,
    )

    @Test
    fun `估算随记录变化重算`() {
        val service = service(periods = stableHistory())

        val before = service.estimate(today)
        assertEquals(EstimateCondition.SUFFICIENT, before.condition)
        assertEquals(LocalDate.of(2026, 12, 21), before.range!!.start)

        // 补录一次更早的出血：周期样本变多，锚点不变，区间按新的最短与最长周期收敛。
        service.upsertPeriod(
            BleedingPeriod("bl_0", LocalDate.of(2026, 8, 4), LocalDate.of(2026, 8, 8)),
        )

        val after = service.estimate(today)
        assertEquals(4, after.sampleCount)
        assertEquals(LocalDate.of(2026, 12, 21), after.range!!.start)
    }

    @Test
    fun `删除记录后重算回历史不足`() {
        val service = service(periods = stableHistory())
        assertEquals(EstimateCondition.SUFFICIENT, service.estimate(today).condition)

        // 删掉三段，只剩两段时不再有足够的周期样本。
        service.deletePeriod("bl_1")
        service.deletePeriod("bl_2")
        service.deletePeriod("bl_3")

        val after = service.estimate(today)
        assertEquals(EstimateCondition.INSUFFICIENT_HISTORY, after.condition)
        assertNull(after.range)
    }

    @Test
    fun `服药计划变化后重算`() {
        val medication = FakeMedicationStatus()
        val service = service(periods = stableHistory(), medication = medication)

        assertEquals(EstimateCondition.SUFFICIENT, service.estimate(today).condition)

        // 建立药板后进入服药期间：条件变为以实际记录为主，不再给日期范围。
        medication.change(onMedication = true)

        val during = service.estimate(today)
        assertEquals(EstimateCondition.ON_MEDICATION, during.condition)
        assertNull(during.range)
        assertNotNull(during.basis)

        // 停用服药计划后回到足够记录的条件。
        medication.change(onMedication = false)

        assertEquals(EstimateCondition.SUFFICIENT, service.estimate(today).condition)
    }

    @Test
    fun `服药期间不推断排卵或生育窗口`() {
        val medication = FakeMedicationStatus()
        medication.onMedication = true
        val service = service(periods = stableHistory(), medication = medication)

        val estimate = service.estimate(today)

        // 估算只给出出血开始日期范围，不含任何排卵或生育信息；服药期间不给范围。
        assertEquals(EstimateCondition.ON_MEDICATION, estimate.condition)
        assertNull(estimate.range)
        assertNull(estimate.basis?.referenceStarts?.firstOrNull { it.isAfter(today) })
    }

    @Test
    fun `没有服药端口时按不在服药期间处理`() {
        val service = service(periods = stableHistory())

        assertEquals(EstimateCondition.SUFFICIENT, service.estimate(today).condition)
    }

    @Test
    fun `药盒读取失败时不推断未服药且恢复时无需修改计划就能重算`() = runTest {
        val medication = FakeMedicationStatus()
        medication.storageState.value = StorageState.LOADING
        val service = service(periods = stableHistory(), medication = medication)
        val seen = mutableListOf<EstimateCondition>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            service.observeEstimate(today).collect { seen += it.condition }
        }
        runCurrent()
        medication.storageState.value = StorageState.LOAD_FAILED
        runCurrent()
        assertEquals(EstimateCondition.DATA_UNAVAILABLE, service.estimate(today).condition)
        medication.storageState.value = StorageState.CLEAR_FAILED
        runCurrent()
        val unavailable = service.estimate(today)
        assertEquals(EstimateCondition.DATA_UNAVAILABLE, unavailable.condition)
        assertNull(unavailable.range)
        assertNull(unavailable.basis)
        assertNull(unavailable.shortageReason)

        medication.onMedication = true
        medication.storageState.value = StorageState.SAVED
        runCurrent()
        assertEquals(listOf(EstimateCondition.DATA_UNAVAILABLE, EstimateCondition.ON_MEDICATION), seen)
    }

    @Test
    fun `经期空库重读成功后才显示记录不足`() = runTest {
        val store = object : PeriodStore by InMemoryPeriodStore() {
            override val storageState = MutableStateFlow(StorageState.LOAD_FAILED)
            override val isLoaded get() = storageState.value.isLoaded
        }
        val service = PeriodService(FixedClock(Instant.parse("2026-12-07T01:30:00Z"), zone), store)
        val seen = mutableListOf<EstimateCondition>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            service.observeEstimate(today).collect { seen += it.condition }
        }
        runCurrent()
        store.storageState.value = StorageState.SAVED
        runCurrent()
        assertEquals(listOf(EstimateCondition.DATA_UNAVAILABLE, EstimateCondition.INSUFFICIENT_HISTORY), seen)
    }

    @Test
    fun `观察估算在记录变化时发出新值`() = runTest {
        val service = service(periods = stableHistory())

        val seen = mutableListOf<EstimateCondition>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            service.observeEstimate(today).collect { seen += it.condition }
        }
        runCurrent()

        service.deletePeriod("bl_1")
        service.deletePeriod("bl_2")
        service.deletePeriod("bl_3")
        runCurrent()
        job.cancel()

        assertEquals(EstimateCondition.SUFFICIENT, seen.first())
        assertEquals(EstimateCondition.INSUFFICIENT_HISTORY, seen.last())
    }

    @Test
    fun `观察估算在服药计划变化时发出新值`() = runTest {
        val medication = FakeMedicationStatus()
        val service = service(periods = stableHistory(), medication = medication)

        val seen = mutableListOf<EstimateCondition>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            service.observeEstimate(today).collect { seen += it.condition }
        }
        runCurrent()

        medication.change(onMedication = true)
        runCurrent()
        job.cancel()

        assertEquals(EstimateCondition.SUFFICIENT, seen.first())
        assertEquals(EstimateCondition.ON_MEDICATION, seen.last())
    }
}
