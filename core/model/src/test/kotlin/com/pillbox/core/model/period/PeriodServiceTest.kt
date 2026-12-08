package com.pillbox.core.model.period

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 经期模块的快记规则。
 *
 * 对应 Issue #7 的验收条件：每项可单独填写、编辑与清除，同一天可合并更新；
 * 「未填写」与用户主动选择的「无痛经」必须区分；
 * 切换日期显示各自的记录，历史日期可补记与修改。
 */
class PeriodServiceTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 7)
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun service(
        symptoms: List<SymptomDay> = emptyList(),
        periods: List<BleedingPeriod> = emptyList(),
        dateTime: String = "2026-12-07T09:30:00+08:00",
    ): PeriodService = PeriodService(
        clock = FixedClock(Instant.parse(dateTime), zone),
        store = InMemoryPeriodStore(
            PeriodRecords(periods = periods, symptoms = symptoms),
        ),
    )

    @Test
    fun `未填写的日期没有记录`() {
        val service = service()

        assertNull(service.symptoms(today))
    }

    @Test
    fun `主动选择无痛经与未填写是可区分的两件事`() {
        val service = service()

        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE))

        // 显式值说明用户选了「无痛经」，不是「没填」。
        assertEquals(PainLevel.NONE, service.symptoms(today)?.pain)
        // 其余三项仍是未填写，不因为填了一项就被补上默认值。
        assertNull(service.symptoms(today)?.mood)
        assertNull(service.symptoms(today)?.energy)
        assertNull(service.symptoms(today)?.sleep)
    }

    @Test
    fun `同一天可以合并更新不同项`() {
        val service = service()

        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MODERATE))
        service.setSymptom(today, SymptomField.MOOD, SymptomLevel.Mood(MoodLevel.IRRITABLE))
        service.setSymptom(today, SymptomField.ENERGY, SymptomLevel.Energy(EnergyLevel.LOW))
        service.setSymptom(today, SymptomField.SLEEP, SymptomLevel.Sleep(SleepLevel.BAD))

        val symptom = service.symptoms(today)
        assertEquals(PainLevel.MODERATE, symptom?.pain)
        assertEquals(MoodLevel.IRRITABLE, symptom?.mood)
        assertEquals(EnergyLevel.LOW, symptom?.energy)
        assertEquals(SleepLevel.BAD, symptom?.sleep)
    }

    @Test
    fun `编辑一项不影响其他项`() {
        val service = service()

        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MILD))
        service.setSymptom(today, SymptomField.MOOD, SymptomLevel.Mood(MoodLevel.CALM))
        // 把痛经改成重度，情绪保持原值。
        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.SEVERE))

        assertEquals(PainLevel.SEVERE, service.symptoms(today)?.pain)
        assertEquals(MoodLevel.CALM, service.symptoms(today)?.mood)
    }

    @Test
    fun `清除一项后其余项保留`() {
        val service = service()

        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE))
        service.setSymptom(today, SymptomField.MOOD, SymptomLevel.Mood(MoodLevel.LOW))

        service.setSymptom(today, SymptomField.PAIN, null)

        // 清除后是「未填写」，不是「无痛经」。
        assertNull(service.symptoms(today)?.pain)
        assertEquals(MoodLevel.LOW, service.symptoms(today)?.mood)
    }

    @Test
    fun `四项都清除后该日不再有记录`() {
        val service = service()

        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE))
        service.setSymptom(today, SymptomField.PAIN, null)

        assertNull(service.symptoms(today))
    }

    @Test
    fun `字段与取值类型不匹配时拒绝写入`() {
        val service = service()

        val result = service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Mood(MoodLevel.LOW))

        assertTrue(result is WriteResult.Error)
        assertEquals(Reason.INVALID_SYMPTOM_VALUE, (result as WriteResult.Error).reason)
        assertNull(service.symptoms(today))
    }

    @Test
    fun `未来日期不能提前填写快记`() {
        val service = service()

        val result = service.setSymptom(
            today.plusDays(1),
            SymptomField.PAIN,
            SymptomLevel.Pain(PainLevel.NONE),
        )

        assertTrue(result is WriteResult.Error)
        assertEquals(Reason.FUTURE_SYMPTOM, (result as WriteResult.Error).reason)
        assertNull(service.symptoms(today.plusDays(1)))
    }

    @Test
    fun `历史日期可以补记`() {
        val service = service()
        val backfill = LocalDate.of(2026, 11, 30)

        val result = service.setSymptom(backfill, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MODERATE))

        assertTrue(result is WriteResult.Ok)
        assertEquals(PainLevel.MODERATE, service.symptoms(backfill)?.pain)
    }

    @Test
    fun `切换日期显示各自的记录互不串用`() {
        val service = service()
        val other = today.minusDays(1)

        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE))
        service.setSymptom(other, SymptomField.MOOD, SymptomLevel.Mood(MoodLevel.IRRITABLE))

        // 12-07 只看得到自己填的那一项。
        assertEquals(PainLevel.NONE, service.symptoms(today)?.pain)
        assertNull(service.symptoms(today)?.mood)
        // 12-06 也只显示自己的。
        assertNull(service.symptoms(other)?.pain)
        assertEquals(MoodLevel.IRRITABLE, service.symptoms(other)?.mood)
    }

    @Test
    fun `区间内可以回看历史快记`() {
        val service = service()

        service.setSymptom(LocalDate.of(2026, 11, 30), SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MODERATE))
        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE))
        service.setSymptom(LocalDate.of(2026, 12, 3), SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MILD))

        val inRange = service.symptomsIn(
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 12, 31),
        )

        assertEquals(3, inRange.size)
        assertEquals(LocalDate.of(2026, 11, 30), inRange.first().date)
        assertEquals(LocalDate.of(2026, 12, 7), inRange.last().date)
    }

    @Test
    fun `区间外的记录不会被回看命中`() {
        val service = service()

        service.setSymptom(LocalDate.of(2026, 10, 30), SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MILD))

        assertTrue(service.symptomsIn(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31)).isEmpty())
    }

    @Test
    fun `清除数据后回到没有记录的状态`() {
        val service = service()
        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE))

        service.onDataCleared()

        assertNull(service.symptoms(today))
    }

    @Test
    fun `清除数据后可以重新填写`() {
        val service = service()
        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.NONE))
        service.onDataCleared()

        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MILD))

        assertEquals(PainLevel.MILD, service.symptoms(today)?.pain)
    }

    @Test
    fun `重复写入同一项只保留一个值`() {
        val service = service()

        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.MILD))
        service.setSymptom(today, SymptomField.PAIN, SymptomLevel.Pain(PainLevel.SEVERE))

        assertEquals(1, service.symptomsIn(today, today).size)
        assertEquals(PainLevel.SEVERE, service.symptoms(today)?.pain)
    }
}
