package com.pillbox.core.model.period

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.period.EndCheckAction.LATER
import com.pillbox.core.model.period.EndCheckAction.ONGOING
import com.pillbox.core.model.store.StorageState
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EndCheckTest {
    private val day = LocalDate.of(2027, 1, 2)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val clock = MutableClock(day.atStartOfDay(zone).toInstant(), zone)
    private val period = BleedingPeriod("a", day.minusDays(7))
    private val initial = PeriodRecords(periods = listOf(period))
    private val store = InMemoryPeriodStore(initial)
    private val service = PeriodService(clock, store)
    private val ok = WriteResult.Ok(Unit)
    private val invalid = WriteResult.Error(WriteResult.Reason.INVALID_RANGE)
    private val failed = WriteResult.Error(WriteResult.Reason.WRITE_FAILED)

    @Test fun thresholdCountsTheFirstDayAcrossYearsAndLeapDay() {
        assertEquals(8, service.endChecks().single().threshold)
        assertEquals(1, service.endChecks(period.startDate).single().dayIndex)
        for (threshold in listOf(5, 8, 10)) {
            assertEquals(ok, service.setEndCheckThreshold(threshold))
            val due = period.startDate.plusDays(threshold - 1L)
            assertFalse(service.endChecks(due.minusDays(1)).single().due)
            assertTrue(service.endChecks(due).single().due)
            assertTrue(service.endChecks(due.plusDays(1)).single().due)
        }
        val leap = PeriodRecords(periods = listOf(BleedingPeriod("leap", LocalDate.of(2028, 2, 23))))
        assertFalse(leap.endChecks(LocalDate.of(2028, 2, 29)).single().due)
        assertTrue(leap.endChecks(LocalDate.of(2028, 3, 1)).single().due)
        for (bad in listOf(-1, 1, 7, 11)) assertEquals(invalid, service.setEndCheckThreshold(bad))
        assertEquals(10, store.records.value.endCheckThreshold)
    }

    @Test fun independentOpenPeriodsIncludeNotYetDueAndExcludeAmbiguousIds() {
        val periods = listOf(
            period.copy(id = "b"), period, BleedingPeriod("new", day),
            BleedingPeriod("future", day.plusDays(1)), period.copy(id = "ended", endDate = day),
            period.copy(id = "duplicated"), BleedingPeriod("duplicated", day),
        )
        store.save(initial.copy(periods = periods))
        val checks = service.endChecks()
        assertEquals(listOf("new", "a", "b"), checks.map { it.period.id })
        assertEquals(listOf(false, true, true), checks.map { it.due })
        assertEquals(invalid, service.deferEndCheck(checks[0], LATER))
        assertEquals(ok, service.deferEndCheck(checks[1], ONGOING))
        assertEquals(listOf("b"), service.endChecks().filter { it.due }.map { it.period.id })
        val preview = requireNotNull(service.previewEndCheck(checks[2], day))
        assertEquals(ok, service.confirmPeriodChange(preview, removeUncovered = false))
        assertEquals(day, store.records.value.periods.single { it.id == "b" }.endDate)
        assertEquals(mapOf("a" to day.plusDays(3)), store.records.value.endCheckDeferrals)
    }

    @Test fun laterSurvivesRestartAndRetryDoesNotMoveTheNextDate() {
        val check = service.endChecks().single()
        assertEquals(ok, service.deferEndCheck(check, LATER))
        assertEquals(ok, service.deferEndCheck(check, LATER))
        assertEquals(invalid, service.deferEndCheck(check, ONGOING))
        val saved = initial.copy(endCheckDeferrals = mapOf("a" to day.plusDays(1)))
        assertEquals(saved, store.records.value)
        val restarted = PeriodService(clock, InMemoryPeriodStore(saved))
        assertFalse(restarted.endChecks().single().due)
        clock.advanceToNextMidnight()
        assertEquals(ok, restarted.deferEndCheck(check, LATER))
        assertTrue(restarted.endChecks().single().due)
        assertEquals(invalid, restarted.undoEndCheck(check, LATER))
        assertEquals(saved, restarted.observeRecords().value)
    }

    @Test fun ongoingWaitsThreeLocalDaysAndUndoRestoresTheOriginalDeferral() {
        val prior = initial.copy(endCheckDeferrals = mapOf("a" to day))
        store.save(prior)
        val check = service.endChecks().single()
        assertEquals(ok, service.deferEndCheck(check, ONGOING))
        assertEquals(invalid, service.undoEndCheck(check, LATER))
        assertEquals(ok, service.undoEndCheck(check, ONGOING))
        assertEquals(ok, service.undoEndCheck(check, ONGOING))
        assertEquals(prior, store.records.value)
        assertEquals(ok, service.deferEndCheck(check, ONGOING))
        repeat(3) {
            assertFalse(service.endChecks().single().due)
            clock.advanceToNextMidnight()
        }
        assertTrue(service.endChecks().single().due)
        assertEquals(ok, service.deferEndCheck(service.endChecks().single(), LATER))
        assertEquals(invalid, service.undoEndCheck(check, ONGOING))
        assertEquals(day.plusDays(4), store.records.value.endCheckDeferrals["a"])
    }

    @Test fun daylightSavingAndZoneChangesUseCalendarDates() {
        val la = ZoneId.of("America/Los_Angeles")
        val spring = LocalDate.of(2027, 3, 14)
        val local = MutableClock(spring.atStartOfDay(la).toInstant(), la)
        val west = PeriodService(local, store)
        assertEquals(ok, west.deferEndCheck(west.endChecks().single(), LATER))
        val saved = store.records.value
        local.advanceSeconds(23L * 3600 - 1)
        assertFalse(west.endChecks().single().due)
        val east = PeriodService(FixedClock(local.now(), zone), store)
        assertTrue(east.endChecks().single().due)
        assertEquals(invalid, west.deferEndCheck(east.endChecks().single(), ONGOING))
        local.advanceSeconds(1)
        assertTrue(west.endChecks().single().due)
        assertEquals(saved, store.records.value)
        assertEquals(spring.plusDays(1), saved.endCheckDeferrals["a"])
    }

    @Test fun disabledStillAllowsManualSelectionAndClearsPendingDeferrals() {
        val original = service.endChecks().single()
        assertEquals(ok, service.deferEndCheck(original, ONGOING))
        assertEquals(ok, service.setEndCheckThreshold(5))
        assertFalse(service.endChecks().single().due)
        assertEquals(ok, service.setEndCheckThreshold(0))
        assertEquals(initial.copy(endCheckThreshold = 0), store.records.value)
        val disabled = service.endChecks().single()
        assertFalse(disabled.due)
        assertEquals(invalid, service.deferEndCheck(disabled, LATER))
        assertNull(service.previewEndCheck(original, day))
        val preview = requireNotNull(service.previewEndCheck(disabled, day))
        assertEquals(ok, service.confirmPeriodChange(preview, removeUncovered = false))
        assertTrue(service.endChecks().isEmpty())
    }

    @Test fun staleStartOrIdCannotEndOrDeferAnotherPeriod() {
        val check = service.endChecks().single()
        val preview = requireNotNull(service.previewEndCheck(check, day))
        val changed = period.copy(startDate = period.startDate.minusDays(1))
        assertEquals(WriteResult.Ok(changed), service.upsertPeriod(changed))
        assertEquals(invalid, service.deferEndCheck(check, ONGOING))
        assertEquals(invalid, service.confirmPeriodChange(preview, removeUncovered = false))
        assertNull(service.previewEndCheck(check, day))
        assertEquals(ok, service.deletePeriod("a"))
        val other = period.copy(id = "other")
        assertEquals(WriteResult.Ok(other), service.upsertPeriod(other))
        assertEquals(invalid, service.deferEndCheck(check, LATER))
        assertNull(service.previewEndCheck(check, day))
        assertEquals(initial.copy(periods = listOf(other)), store.records.value)
    }

    @Test fun editEndAndDeleteClearOnlyTheAffectedDeferral() {
        val other = BleedingPeriod("other", day.minusDays(9))
        val saved = initial.copy(
            periods = listOf(other, period),
            endCheckDeferrals = mapOf("other" to day.plusDays(1), "a" to day.plusDays(3)),
        )
        val keep = mapOf("other" to day.plusDays(1))
        store.save(saved)
        assertEquals(WriteResult.Ok(period), service.upsertPeriod(period))
        assertEquals(saved, store.records.value)
        val corrected = period.copy(startDate = period.startDate.plusDays(1))
        assertEquals(WriteResult.Ok(corrected), service.upsertPeriod(corrected))
        assertEquals(keep, store.records.value.endCheckDeferrals)
        store.save(saved)
        assertEquals(ok, service.endBleeding(day))
        assertEquals(keep, store.records.value.endCheckDeferrals)
        store.save(saved)
        assertEquals(ok, service.deletePeriod("a"))
        assertEquals(keep, store.records.value.endCheckDeferrals)
        store.save(saved)
        val deletion = requireNotNull(service.previewPeriodChange("a", null))
        assertEquals(ok, service.confirmPeriodChange(deletion, removeUncovered = false))
        assertEquals(keep, store.records.value.endCheckDeferrals)
        service.onDataCleared()
        assertEquals(PeriodRecords(), store.records.value)
    }

    @Test fun endPreviewRequiresFreshConsentAndPreservesAmountsByDefault() {
        val saved = initial.copy(amounts = mapOf(day to BleedingAmount.LIGHT))
        store.save(saved)
        val check = service.endChecks().single()
        assertNull(service.previewEndCheck(check, period.startDate.minusDays(1)))
        assertNull(service.previewEndCheck(check, day.plusDays(1)))
        val end = day.minusDays(1)
        val stale = requireNotNull(service.previewEndCheck(check, end))
        assertEquals(saved.amounts, stale.uncovered)
        assertEquals(saved, store.records.value)
        assertEquals(ok, service.deferEndCheck(check, LATER))
        assertEquals(invalid, service.confirmPeriodChange(stale, removeUncovered = true))
        val next = requireNotNull(service.previewEndCheck(service.endChecks().single(), end))
        assertEquals(ok, service.setAmount(day, BleedingAmount.MODERATE))
        assertEquals(invalid, service.confirmPeriodChange(next, removeUncovered = true))
        val fresh = requireNotNull(service.previewEndCheck(service.endChecks().single(), end))
        repeat(2) { assertEquals(ok, service.confirmPeriodChange(fresh, removeUncovered = false)) }
        assertEquals(period.copy(endDate = end), store.records.value.periods.single())
        assertEquals(BleedingAmount.MODERATE, store.records.value.amounts[day])
        assertTrue(store.records.value.endCheckDeferrals.isEmpty())
    }

    @Test fun failedWritesCanRetryAndUntrustedSnapshotsDoNotOfferActions() {
        val guarded = object : PeriodStore {
            override val records = store.records
            override val storageState = MutableStateFlow(StorageState.SAVED)
            var writable = false
            override fun save(records: PeriodRecords) = writable && store.save(records)
        }
        val guardedService = PeriodService(clock, guarded)
        val check = guardedService.endChecks().single()
        val preview = requireNotNull(guardedService.previewEndCheck(check, day))
        assertEquals(failed, guardedService.deferEndCheck(check, LATER))
        assertEquals(failed, guardedService.setEndCheckThreshold(5))
        guarded.writable = true
        for (state in listOf(StorageState.LOADING, StorageState.LOAD_FAILED, StorageState.CLEAR_FAILED)) {
            guarded.storageState.value = state
            assertTrue(guardedService.endChecks().isEmpty())
            assertNull(guardedService.previewEndCheck(check, day))
            assertEquals(failed, guardedService.confirmPeriodChange(preview, removeUncovered = false))
            assertEquals(failed, guardedService.deferEndCheck(check, LATER))
            assertEquals(failed, guardedService.setEndCheckThreshold(5))
        }
        assertEquals(initial, store.records.value)
        guarded.storageState.value = StorageState.SAVED
        assertEquals(ok, guardedService.deferEndCheck(check, LATER))
        assertEquals(day.plusDays(1), store.records.value.endCheckDeferrals["a"])
    }
}
