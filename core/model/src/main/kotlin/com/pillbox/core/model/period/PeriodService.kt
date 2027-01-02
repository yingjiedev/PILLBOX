package com.pillbox.core.model.period

import com.pillbox.core.model.RecordId
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.MedicationStatus
import com.pillbox.core.model.contract.PeriodModule
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.contract.merge
import com.pillbox.core.model.store.DataClearTarget
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.model.store.savedState
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan

/**
 * 经期模块的业务实现。
 *
 * 与 [com.pillbox.core.model.medbox.PillboxService] 同构：
 * 业务规则在这里，界面只依赖本模块的模型与命令，存储由 [PeriodStore] 提供。
 *
 * @param clock 时钟端口；「今天」与未来日期判断都从这里取。
 * @param store 记录快照的读写端口。
 */
class PeriodService(
    private val clock: Clock,
    private val store: PeriodStore,
    /**
     * 服药状态的只读端口。
     *
     * 经期模块只读取它，不写入药盒数据：
     * 服药期间以实际记录为主，估算只作参考。
     * 未提供时按「不在服药期间」处理。
     */
    private val medication: MedicationStatus? = null,
) : PeriodModule, DataClearTarget {

    val storageState get() = store.storageState
    fun retryStorage() = store.retry()

    private val records: PeriodRecords get() = store.records.value

    /** 写入信号：跟随记录快照，任何写入都会让今日页重新读取摘要。 */
    override val version: Flow<Int> = store.records.scan(0) { count, _ -> count + 1 }

    override fun todaySummary(): PeriodTodaySummary {
        val today = clock.today()
        // 今天落在区间内（进行中，或结束日在今天之后）即为正在出血。
        // 多个区间覆盖今天时取开始日最晚的一段。
        val covering = records.periods
            .filter { it.startDate <= today && (it.endDate?.isAfter(today) ?: true) }
            .maxByOrNull { it.startDate }
        if (covering != null) {
            val dayIndex = ChronoUnit.DAYS.between(covering.startDate, today).toInt() + 1
            return PeriodTodaySummary.Bleeding(covering.startDate, dayIndex)
        }

        // LastEnded 只统计结束日不晚于今天的区间。
        val last = records.periods
            .filter { it.endDate != null && !it.endDate!!.isAfter(today) }
            .maxByOrNull { it.endDate!! }
            ?: return PeriodTodaySummary.NoRecord

        val daysSinceEnd = ChronoUnit.DAYS.between(last.endDate!!, today).toInt()
        return PeriodTodaySummary.LastEnded(last.startDate, last.endDate!!, daysSinceEnd)
    }

    /** 量值可独立于区间存在，跨模块摘要不暴露备注正文。 */
    fun reviewOn(date: LocalDate): PeriodDayReview {
        val snapshot = records
        val start = snapshot.periods.overlapping(date, date, clock.today()).maxOfOrNull { it.startDate }
        return PeriodDayReview(
            bleedingDay = start?.let { ChronoUnit.DAYS.between(it, date).toInt() + 1 },
            amount = snapshot.amounts[date],
            symptoms = snapshot.symptoms.firstOrNull { it.date == date },
            hasNote = date in snapshot.notes,
            commonSymptoms = snapshot.commonSymptoms[date].orEmpty(),
        )
    }

    override fun symptoms(date: LocalDate): SymptomDay? =
        records.symptoms.firstOrNull { it.date == date }

    override fun symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay> =
        records.symptoms
            .filter { it.date in from..to }
            .sortedBy { it.date }

    /**
     * 设置一项快记。
     *
     * 只影响被指定的那一项，其余三项保持原值；
     * [value] 为 null 表示清除该项，回到「未填写」。
     * 四项都清空时该日不再有记录，读取时等同于没有这一行。
     */
    override fun setSymptom(
        date: LocalDate,
        field: SymptomField,
        value: SymptomLevel?,
    ): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        // 快记只记录已经发生的事实，未来日期不能提前填写。
        if (date.isAfter(clock.today())) {
            return WriteResult.Error(Reason.FUTURE_SYMPTOM)
        }

        val current = symptoms(date) ?: SymptomDay(date)
        val updated = current.merge(field, value)
            ?: return WriteResult.Error(Reason.INVALID_SYMPTOM_VALUE)

        val kept = records.symptoms.filterNot { it.date == date }
        val next = if (updated.isEmpty) kept else kept + updated
        if (!store.save(records.copy(symptoms = next))) {
            return WriteResult.Error(Reason.WRITE_FAILED)
        }
        return WriteResult.Ok(Unit)
    }

    override fun periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod> =
        records.periods.overlapping(from, to, clock.today())

    /** 重试提交目标状态，不反转现有选择。取消最后一项后该日回到未填写。 */
    fun setCommonSymptom(date: LocalDate, symptom: CommonSymptom, selected: Boolean): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        if (date > clock.today()) return WriteResult.Error(Reason.FUTURE_SYMPTOM)
        val current = records
        val saved = current.commonSymptoms[date].orEmpty()
        if ((symptom in saved) == selected) return WriteResult.Ok(Unit)
        val updated = if (selected) saved + symptom else saved - symptom
        val days = if (updated.isEmpty()) current.commonSymptoms - date else current.commonSymptoms + (date to updated)
        if (!store.save(current.copy(commonSymptoms = days))) return WriteResult.Error(Reason.WRITE_FAILED)
        return WriteResult.Ok(Unit)
    }

    fun setCommonPreferences(preferences: CommonSymptomPreferences): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val next = preferences.copy(order = preferences.order.toList(), visible = preferences.visible.toSet())
        if (next.order.size != CommonSymptom.entries.size || !next.order.containsAll(CommonSymptom.entries)) {
            return WriteResult.Error(Reason.INVALID_SYMPTOM_VALUE)
        }
        val current = records
        if (current.commonPreferences == next) return WriteResult.Ok(Unit)
        if (!store.save(current.copy(commonPreferences = next))) return WriteResult.Error(Reason.WRITE_FAILED)
        return WriteResult.Ok(Unit)
    }

    /** 备注归属用户选择的日历日。仅显式传入 null 才删除，空白草稿不得覆盖原文。 */
    fun setNote(date: LocalDate, text: String?): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val current = records
        if (text != null && (text.isBlank() || (date > clock.today() && date !in current.notes))) {
            return WriteResult.Error(Reason.INVALID_RANGE)
        }
        val note = text?.trim()?.let(::PrivateNote)
        if (current.notes[date] == note) return WriteResult.Ok(Unit)
        val updated = if (note == null) current.notes - date else current.notes + (date to note)
        if (!store.save(current.copy(notes = updated))) return WriteResult.Error(Reason.WRITE_FAILED)
        return WriteResult.Ok(Unit)
    }

    fun setAmount(date: LocalDate, amount: BleedingAmount?): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val current = records
        val next = current.setAmount(date, amount, clock.today()) ?: return WriteResult.Error(Reason.INVALID_RANGE)
        if (next !== current && !store.save(next)) return WriteResult.Error(Reason.WRITE_FAILED)
        return WriteResult.Ok(Unit)
    }

    fun previewPeriodChange(id: String, replacement: BleedingPeriod?): BleedingAmountPreview? =
        if (store.isLoaded) records.previewPeriodChange(id, replacement, clock.today()) else null

    /** 按全部有效进行中区间返回，界面仅在 due 为 true 时展示询问。 */
    fun endChecks(today: LocalDate = clock.today()): List<EndCheck> =
        if (canCheckEnd()) records.endChecks(today) else emptyList()

    fun setEndCheckThreshold(days: Int): WriteResult<Unit> =
        updateEndCheck { it.withEndCheckThreshold(days) }

    fun deferEndCheck(check: EndCheck, action: EndCheckAction): WriteResult<Unit> =
        updateEndCheck { it.changeEndCheck(check, action, clock.today(), undo = false) }

    fun undoEndCheck(check: EndCheck, action: EndCheckAction): WriteResult<Unit> =
        updateEndCheck { it.changeEndCheck(check, action, clock.today(), undo = true) }

    /** 不写入。由用户核对结束日及相关量值后，再调用 confirmPeriodChange。 */
    fun previewEndCheck(check: EndCheck, endDate: LocalDate): BleedingAmountPreview? {
        if (!canCheckEnd()) return null
        val today = clock.today()
        val current = records
        if (check !in current.endChecks(today)) return null
        return current.previewPeriodChange(check.period.id, check.period.copy(endDate = endDate), today)
            ?.copy(endCheck = check)
    }

    private fun canCheckEnd(): Boolean = store.isLoaded && storageState.value != StorageState.CLEAR_FAILED

    private fun updateEndCheck(change: (PeriodRecords) -> PeriodRecords?): WriteResult<Unit> {
        if (!canCheckEnd()) return WriteResult.Error(Reason.WRITE_FAILED)
        val current = records
        val next = change(current) ?: return WriteResult.Error(Reason.INVALID_RANGE)
        if (next !== current && !store.save(next)) return WriteResult.Error(Reason.WRITE_FAILED)
        return WriteResult.Ok(Unit)
    }

    fun confirmPeriodChange(preview: BleedingAmountPreview, removeUncovered: Boolean): WriteResult<Unit> {
        if (!store.isLoaded || (preview.endCheck != null && !canCheckEnd())) {
            return WriteResult.Error(Reason.WRITE_FAILED)
        }
        val current = records
        val next = current.confirmPeriodChange(preview, clock.today(), removeUncovered)
            ?: return WriteResult.Error(Reason.INVALID_RANGE)
        if (next !== current && !store.save(next)) return WriteResult.Error(Reason.WRITE_FAILED)
        return WriteResult.Ok(Unit)
    }

    override fun startBleeding(date: LocalDate): WriteResult<BleedingPeriod> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        if (date.isAfter(clock.today())) {
            return WriteResult.Error(Reason.INVALID_RANGE)
        }

        // 重复点击开始：该日期已在进行中的区间里时返回同一段，不新建。
        val covering = records.periods
            .filter { it.isOngoing && it.startDate <= date }
            .maxByOrNull { it.startDate }
        if (covering != null) return WriteResult.Ok(covering)

        val period = BleedingPeriod(
            id = RecordId.newId(),
            startDate = date,
            endDate = null,
        )
        return savePeriod(period)
    }

    override fun endBleeding(date: LocalDate): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        if (date.isAfter(clock.today())) {
            return WriteResult.Error(Reason.INVALID_RANGE)
        }

        // 没有进行中的区间时幂等成功。
        val ongoing = records.periods
            .filter { it.isOngoing && it.startDate <= date }
            .maxByOrNull { it.startDate }
            ?: return WriteResult.Ok(Unit)

        return when (val saved = savePeriod(ongoing.copy(endDate = date))) {
            is WriteResult.Ok -> WriteResult.Ok(Unit)
            is WriteResult.Error -> saved
        }
    }

    override fun upsertPeriod(period: BleedingPeriod): WriteResult<BleedingPeriod> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val today = clock.today()
        val end = period.endDate
        if (end != null && end.isBefore(period.startDate)) {
            return WriteResult.Error(Reason.INVALID_RANGE)
        }
        if (period.startDate.isAfter(today) || (end != null && end.isAfter(today))) {
            return WriteResult.Error(Reason.INVALID_RANGE)
        }
        return savePeriod(period)
    }

    override fun deletePeriod(id: String): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        if (previewPeriodChange(id, null)?.requiresConfirmation == true) return WriteResult.Error(Reason.INVALID_RANGE)
        if (!store.save(records.replacePeriod(id, null))) {
            return WriteResult.Error(Reason.WRITE_FAILED)
        }
        return WriteResult.Ok(Unit)
    }

    /** 清除本机数据后复位为「无记录」；持久化清理由存储层负责。 */
    override fun onDataCleared() {
        store.clear()
    }

    /** 观察整个快照；界面据此重算月历与摘要。 */
    fun observeRecords(): StateFlow<PeriodRecords> = store.records

    /**
     * 基于历史出血记录的日期估算。
     *
     * 只读：结果完全由当前记录与服药状态决定，
     * 补录、删除记录或服药计划变化后重新调用即可得到新的估算。
     *
     * @param today 估算的参考日期，默认取时钟的今天。
     */
    fun estimate(today: LocalDate = clock.today()): PeriodEstimate {
        val pillState = medication?.storageState?.value ?: StorageState.SAVED
        if (!store.isLoaded || !pillState.isLoaded || pillState == StorageState.CLEAR_FAILED ||
            storageState.value == StorageState.CLEAR_FAILED
        ) {
            return PeriodEstimate(
                condition = EstimateCondition.DATA_UNAVAILABLE,
                range = null,
                basis = null,
                sampleCount = 0,
                requiredSamples = PeriodEstimator.MIN_SAMPLES,
            )
        }
        return PeriodEstimator.estimate(
            periods = records.periods,
            today = today,
            onMedication = medication?.isOnMedication(today) == true,
        )
    }

    /**
     * 观察估算结果。
     *
     * 记录变化或服药计划变化时都会重新计算，
     * 界面不需要自己判断何时重算。
     */
    fun observeEstimate(today: LocalDate = clock.today()): Flow<PeriodEstimate> =
        // 空库恢复后快照可能不变，仍需随读取状态重新判断估算条件。
        combine(
            store.records,
            storageState,
            medication?.version ?: flowOf(0),
            medication?.storageState ?: savedState,
        ) { _, _, _, _ -> estimate(today) }.distinctUntilChanged()

    /** 观察闭区间内的出血区间。 */
    fun observePeriods(from: LocalDate, to: LocalDate): Flow<List<BleedingPeriod>> =
        store.records.map { it.periods.overlapping(from, to, clock.today()) }

    /** 观察某一天的快记；该日无记录时为 null。 */
    fun observeSymptom(date: LocalDate): Flow<SymptomDay?> =
        store.records.map { it.symptoms.firstOrNull { day -> day.date == date } }

    /** 观察闭区间内已填写的快记，按日期升序。 */
    fun observeSymptomDays(from: LocalDate, to: LocalDate): Flow<List<SymptomDay>> =
        store.records.map { snapshot ->
            snapshot.symptoms
                .filter { it.date in from..to }
                .sortedBy { it.date }
        }

    private fun savePeriod(period: BleedingPeriod): WriteResult<BleedingPeriod> {
        // 旧调用路径也不能绕过关联量值的去留确认。
        if (previewPeriodChange(period.id, period)?.requiresConfirmation == true) {
            return WriteResult.Error(Reason.INVALID_RANGE)
        }
        if (!store.save(records.replacePeriod(period.id, period))) {
            return WriteResult.Error(Reason.WRITE_FAILED)
        }
        return WriteResult.Ok(period)
    }

    /**
     * 与闭区间有交集的出血区间。
     *
     * 进行中的区间按 [today] 截断，尚未开始的区间不返回：
     * 未来月份不应该出现还没发生的出血。
     */
    private fun List<BleedingPeriod>.overlapping(
        from: LocalDate,
        to: LocalDate,
        today: LocalDate,
    ): List<BleedingPeriod> = filter { period ->
        val start = period.startDate
        val end = period.endDate ?: today
        start <= to && end >= from && (period.endDate != null || start <= today)
    }.sortedBy { it.startDate }
}
