package com.pillbox.core.data.store

import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodStore
import com.pillbox.core.model.store.BleedingAmountStore
import com.pillbox.core.model.store.BleedingPeriodStore
import com.pillbox.core.model.store.CommonSymptomStore
import com.pillbox.core.model.store.PrivateNoteStore
import com.pillbox.core.model.store.SymptomDayStore
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope

/** 全部经期记录、常用症状偏好和结束日提示共用一个快照、一个写入队列和一次 Room 事务。 */
class RoomPeriodStore(
    private val periods: BleedingPeriodStore,
    private val symptoms: SymptomDayStore,
    private val amounts: BleedingAmountStore,
    private val notes: PrivateNoteStore,
    private val commonSymptoms: CommonSymptomStore,
    private val endChecks: EndCheckStore,
    clearAll: suspend () -> Unit,
    scope: CoroutineScope? = null,
    onWriteError: (Throwable) -> Unit = {},
    transaction: suspend (suspend () -> Unit) -> Unit = { it() },
) : PeriodStore {

    private val queue = SnapshotQueue(
        empty = PeriodRecords(),
        scope = scope,
        load = ::load,
        persist = { records -> transaction { persist(records) } },
        clearDisk = clearAll,
        onWriteError = onWriteError,
    )

    override val records get() = queue.records
    override val storageState get() = queue.storageState
    override fun save(records: PeriodRecords) = queue.save(records)
    override fun clear() = queue.clear()
    override fun retry() = queue.retry()
    override suspend fun awaitLoaded() = queue.awaitLoaded()
    suspend fun awaitPendingWrites() = queue.awaitPendingWrites()
    suspend fun <R> duringRestore(block: suspend () -> R): R = queue.duringRestore(block)

    private suspend fun load() = PeriodRecords(
        periods = periods.periodsOverlapping(MIN_DATE, MAX_DATE).sortedBy { it.startDate },
        symptoms = symptoms.symptomsIn(MIN_DATE, MAX_DATE).sortedBy { it.date },
        amounts = amounts.amountsIn(MIN_DATE, MAX_DATE),
        notes = notes.notesIn(MIN_DATE, MAX_DATE),
        commonSymptoms = commonSymptoms.commonSymptoms(),
        commonPreferences = commonSymptoms.commonPreferences(),
        endCheckThreshold = endChecks.threshold(),
        endCheckDeferrals = endChecks.deferrals(),
    )

    private suspend fun persist(records: PeriodRecords) {
        // 即使上一次部分写入或提交后丢失回执，仍以库里实际存在的行计算更新和删除。
        val oldPeriods = periods.periodsOverlapping(MIN_DATE, MAX_DATE).associateBy { it.id }
        val oldSymptoms = symptoms.symptomsIn(MIN_DATE, MAX_DATE).associateBy { it.date }
        val oldAmounts = amounts.amountsIn(MIN_DATE, MAX_DATE)
        val oldNotes = notes.notesIn(MIN_DATE, MAX_DATE)
        val oldCommon = commonSymptoms.commonSymptoms()
        val oldPreferences = commonSymptoms.commonPreferences()

        val targetPeriods = records.periods.associateBy { it.id }
        for ((id, period) in targetPeriods) {
            if (period != oldPeriods[id]) periods.upsertPeriod(period)
        }
        (oldPeriods.keys - targetPeriods.keys).forEach { periods.deletePeriod(it) }

        val targetSymptoms = records.symptoms.associateBy { it.date }
        for ((date, symptom) in targetSymptoms) {
            if (symptom != oldSymptoms[date]) symptoms.upsertSymptom(symptom)
        }
        (oldSymptoms.keys - targetSymptoms.keys).forEach { symptoms.deleteSymptom(it) }

        // 仅应用已确认的每日量值差集，不因某一段区间变更而推断或级联删除。
        for ((date, amount) in records.amounts) {
            if (amount != oldAmounts[date]) amounts.upsertAmount(date, amount)
        }
        (oldAmounts.keys - records.amounts.keys).forEach { amounts.deleteAmount(it) }

        for ((date, note) in records.notes) {
            if (note != oldNotes[date]) notes.upsertNote(date, note)
        }
        (oldNotes.keys - records.notes.keys).forEach { notes.deleteNote(it) }

        for (date in oldCommon.keys + records.commonSymptoms.keys) {
            val selected = records.commonSymptoms[date].orEmpty()
            if (selected != oldCommon[date].orEmpty()) commonSymptoms.setCommonSymptoms(date, selected)
        }
        if (records.commonPreferences != oldPreferences) {
            commonSymptoms.setCommonPreferences(records.commonPreferences)
        }

        if (records.endCheckThreshold != endChecks.threshold()) {
            endChecks.setThreshold(records.endCheckThreshold)
        }
        // 区间使用 REPLACE，旧行删除时可能级联删除延期。更新区间后再读取，避免漏写未变的日期。
        val oldDeferrals = endChecks.deferrals()
        for ((id, nextDate) in records.endCheckDeferrals) {
            require(targetPeriods[id]?.isOngoing == true)
            if (nextDate != oldDeferrals[id]) endChecks.putDeferral(id, nextDate)
        }
        (oldDeferrals.keys - records.endCheckDeferrals.keys).forEach { endChecks.deleteDeferral(it) }
    }

    private companion object {
        val MIN_DATE: LocalDate = LocalDate.of(1, 1, 1)
        val MAX_DATE: LocalDate = LocalDate.of(9999, 12, 31)
    }
}
