package com.pillbox.core.testing

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.PeriodTodaySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * 月经期模块的出血区间增删改查，覆盖验收 C1–C5 的业务规则。
 */
class InMemoryPeriodModuleTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 7)

    private fun clockAt(dateTime: String = "2026-12-07T09:30:00+08:00"): FixedClock =
        FixedClock(Instant.parse(dateTime), SampleData.ZONE)

    private fun module(
        periods: List<BleedingPeriod> = emptyList(),
        dateTime: String = "2026-12-07T09:30:00+08:00",
    ): InMemoryPeriodModule = InMemoryPeriodModule(
        clock = clockAt(dateTime),
        periods = periods,
        symptoms = emptyList(),
    )

    @Test
    fun `开始出血写入进行中的区间`() {
        val module = module()

        val result = module.startBleeding(LocalDate.of(2026, 12, 6))

        assertTrue(result is WriteResult.Ok)
        val period = (result as WriteResult.Ok).value
        assertEquals(LocalDate.of(2026, 12, 6), period.startDate)
        assertTrue(period.isOngoing)
        assertEquals(listOf(period), module.periodsOverlapping(today.minusDays(7), today))
    }

    @Test
    fun `重复点击开始不新建第二段`() {
        val module = module()

        val first = (module.startBleeding(LocalDate.of(2026, 12, 6)) as WriteResult.Ok).value
        val second = (module.startBleeding(LocalDate.of(2026, 12, 7)) as WriteResult.Ok).value

        assertEquals(first.id, second.id)
        assertEquals(1, module.periodsOverlapping(today.minusDays(7), today).size)
    }

    @Test
    fun `结束后同一天回到未记录状态可重复结束`() {
        val module = module()
        val start = LocalDate.of(2026, 12, 4)
        module.startBleeding(start)

        assertTrue(module.endBleeding(LocalDate.of(2026, 12, 6)) is WriteResult.Ok)
        val ended = module.periodsOverlapping(today.minusDays(7), today).single()
        assertEquals(LocalDate.of(2026, 12, 6), ended.endDate)

        // 没有进行中的区间时再结束一次也成功，不报错。
        assertTrue(module.endBleeding(LocalDate.of(2026, 12, 7)) is WriteResult.Ok)
    }

    @Test
    fun `编辑结束日按 id 覆盖且摘要同步`() {
        val module = module()
        val period = (module.startBleeding(LocalDate.of(2026, 12, 4)) as WriteResult.Ok).value

        val edited = period.copy(endDate = LocalDate.of(2026, 12, 5))
        assertTrue(module.upsertPeriod(edited) is WriteResult.Ok)

        val stored = module.periodsOverlapping(today.minusDays(7), today).single()
        assertEquals(LocalDate.of(2026, 12, 5), stored.endDate)
        assertEquals(
            PeriodTodaySummary.LastEnded(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 5), 2),
            module.todaySummary(),
        )
    }

    @Test
    fun `结束日早于开始日时拒绝写入`() {
        val module = module()
        val period = BleedingPeriod(
            id = "bl_invalid",
            startDate = LocalDate.of(2026, 12, 6),
            endDate = LocalDate.of(2026, 12, 4),
        )

        val result = module.upsertPeriod(period)

        assertTrue(result is WriteResult.Error)
        assertEquals(
            WriteResult.Reason.INVALID_RANGE,
            (result as WriteResult.Error).reason,
        )
        assertTrue(module.periodsOverlapping(today.minusDays(7), today).isEmpty())
    }

    @Test
    fun `删除区间后日历查询与摘要都不再返回`() {
        val module = module()
        val period = (module.startBleeding(LocalDate.of(2026, 12, 4)) as WriteResult.Ok).value
        module.endBleeding(LocalDate.of(2026, 12, 6))

        assertTrue(module.deletePeriod(period.id) is WriteResult.Ok)

        assertTrue(module.periodsOverlapping(today.minusDays(7), today).isEmpty())
        assertEquals(PeriodTodaySummary.NoRecord, module.todaySummary())
        // 删除不存在的区间也成功。
        assertTrue(module.deletePeriod(period.id) is WriteResult.Ok)
    }

    @Test
    fun `跨月区间在两个月都能查到`() {
        val module = module(
            periods = listOf(
                BleedingPeriod(
                    id = "bl_1",
                    startDate = LocalDate.of(2026, 11, 29),
                    endDate = LocalDate.of(2026, 12, 2),
                ),
            ),
        )

        assertEquals(1, module.periodsOverlapping(
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 11, 30),
        ).size)
        assertEquals(1, module.periodsOverlapping(
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 31),
        ).size)
        assertEquals(0, module.periodsOverlapping(
            LocalDate.of(2027, 1, 1),
            LocalDate.of(2027, 1, 31),
        ).size)
    }

    @Test
    fun `跨年区间按真实日期覆盖`() {
        val module = module(
            periods = listOf(
                BleedingPeriod(
                    id = "bl_3",
                    startDate = LocalDate.of(2026, 12, 29),
                    endDate = LocalDate.of(2027, 1, 3),
                ),
            ),
        )

        val dates = module.periodsOverlapping(
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2027, 1, 31),
        ).single().dates(asOf = today)

        assertEquals(6, dates.size)
        assertEquals(LocalDate.of(2026, 12, 29), dates.first())
        assertEquals(LocalDate.of(2027, 1, 3), dates.last())
    }

    @Test
    fun `进行中的区间只展开到今天`() {
        val module = module(
            periods = listOf(BleedingPeriod(id = "bl_2", startDate = LocalDate.of(2026, 12, 6))),
        )

        val dates = module.periodsOverlapping(
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 31),
        ).single().dates(asOf = today)

        assertEquals(listOf(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7)), dates)
        assertEquals(PeriodTodaySummary.Bleeding(LocalDate.of(2026, 12, 6), 2), module.todaySummary())
    }
}
