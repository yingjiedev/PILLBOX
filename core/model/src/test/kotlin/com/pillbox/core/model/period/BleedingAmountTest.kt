package com.pillbox.core.model.period

import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.contract.WriteResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BleedingAmountTest {
    private val first = LocalDate.of(2024, 2, 28)
    private val leap = first.plusDays(1)
    private val today = leap.plusDays(1)
    private val tomorrow = today.plusDays(1)
    private val main = BleedingPeriod("main", first, today)
    private val overlap = BleedingPeriod("overlap", leap, leap)
    private val initial = PeriodRecords(listOf(main, overlap))
    private val filled = initial.copy(
        amounts = mapOf(
            today to BleedingAmount.SPOTTING,
            leap to BleedingAmount.MODERATE,
            first to BleedingAmount.LIGHT,
        ),
    )

    private val clock = FixedClock(Instant.parse("2024-03-01T01:00:00Z"), ZoneId.of("Asia/Shanghai"))

    @Test
    fun previewRequiredForEveryPathAndRetainedValuesStayEditableWithoutAnInterval() {
        val store = InMemoryPeriodStore(filled.copy(periods = listOf(main.copy(endDate = null))))
        val service = PeriodService(clock, store)
        val before = store.records.value
        assertTrue(service.endBleeding(leap) is WriteResult.Error)
        assertTrue(service.upsertPeriod(main.copy(startDate = leap)) is WriteResult.Error)
        assertTrue(service.deletePeriod(main.id) is WriteResult.Error)
        assertEquals(before, store.records.value)
        val preview = checkNotNull(service.previewPeriodChange(main.id, null))
        assertTrue(service.confirmPeriodChange(preview, removeUncovered = false) is WriteResult.Ok)
        assertTrue(service.confirmPeriodChange(preview, removeUncovered = false) is WriteResult.Ok)
        assertTrue(service.periodsOverlapping(first, today).isEmpty())
        assertEquals(before.amounts, store.records.value.amounts)
        assertTrue(service.setAmount(first, BleedingAmount.HEAVY) is WriteResult.Ok)
        assertEquals(BleedingAmount.HEAVY, store.records.value.amounts[first])
        assertTrue(service.setAmount(first, null) is WriteResult.Ok)
        assertTrue(service.setAmount(first, BleedingAmount.LIGHT) is WriteResult.Error)
        assertTrue(service.confirmPeriodChange(preview, removeUncovered = true) is WriteResult.Error)
        assertEquals(before.amounts - first, store.records.value.amounts)
    }

    @Test
    fun savedAmountsAreOptionalAndStaleConfirmationCannotDiscardNewerEdits() {
        val store = InMemoryPeriodStore(filled)
        val service = PeriodService(clock, store)
        val preview = checkNotNull(service.previewPeriodChange(main.id, null))
        assertTrue(service.setAmount(today, BleedingAmount.HEAVY) is WriteResult.Ok)
        assertTrue(service.confirmPeriodChange(preview, removeUncovered = true) is WriteResult.Error)
        assertEquals(BleedingAmount.HEAVY, store.records.value.amounts[today])
        val refreshed = checkNotNull(service.previewPeriodChange(main.id, null))
        repeat(2) { assertTrue(service.confirmPeriodChange(refreshed, removeUncovered = true) is WriteResult.Ok) }
        assertEquals(mapOf(leap to BleedingAmount.MODERATE), store.records.value.amounts)
        assertEquals(listOf(overlap), store.records.value.periods)
        service.onDataCleared()
        assertEquals(PeriodRecords(), store.records.value)
    }

    @Test
    fun rejectedStorageWriteNeverReportsSuccessOrChangesSnapshot() {
        val original = InMemoryPeriodStore(filled)
        val rejecting = object : PeriodStore by original {
            override fun save(records: PeriodRecords) = false
        }
        val service = PeriodService(clock, rejecting)
        assertTrue(service.setAmount(today, null) is WriteResult.Error)
        val preview = checkNotNull(service.previewPeriodChange(main.id, null))
        assertTrue(service.confirmPeriodChange(preview, removeUncovered = true) is WriteResult.Error)
        assertSame(filled, original.records.value)
    }

    @Test
    fun overlappingPeriodsShareOneOptionalValuePerDay() {
        assertEquals(listOf("点滴", "少量", "中等", "较多"), BleedingAmount.entries.map { it.label })
        assertNull(initial.amounts[leap])
        val added = initial.setAmount(leap, BleedingAmount.LIGHT, today)!!
        val edited = added.setAmount(leap, BleedingAmount.HEAVY, today)!!
        assertEquals(mapOf(leap to BleedingAmount.HEAVY), edited.amounts)
        assertSame(edited, edited.setAmount(leap, BleedingAmount.HEAVY, today))
        assertEquals(initial, edited.setAmount(leap, null, today))
        assertSame(initial, initial.setAmount(leap, null, today))
    }

    @Test
    fun includesBothEndpointsAndRejectsUncoveredAndFutureDates() {
        val added = initial.setAmount(first, BleedingAmount.LIGHT, today)!!
            .setAmount(today, BleedingAmount.HEAVY, today)!!
        assertEquals(setOf(first, today), added.amounts.keys)
        assertNull(initial.setAmount(first.minusDays(1), BleedingAmount.LIGHT, today))
        val open = PeriodRecords(listOf(main.copy(endDate = null)))
        assertNull(open.setAmount(tomorrow, BleedingAmount.LIGHT, today))
        assertNull(initial.setAmount(today, BleedingAmount.LIGHT, leap))
        assertEquals(BleedingAmount.LIGHT, open.setAmount(tomorrow, BleedingAmount.LIGHT, tomorrow)!!.amounts[tomorrow])
    }

    @Test
    fun deletionPreviewsLossInDateOrderAndKeepsSharedDay() {
        val preview = filled.previewPeriodChange(main.id, null, today)!!
        assertEquals(listOf(first, today), preview.uncovered.keys.toList())
        assertEquals(BleedingAmount.LIGHT, preview.uncovered[first])
        assertTrue(preview.requiresConfirmation)
        assertNull(filled.confirmPeriodChange(preview, today))
        val saved = filled.confirmPeriodChange(preview, today, confirmRemoval = true)!!
        assertEquals(listOf(overlap), saved.periods)
        assertEquals(mapOf(leap to BleedingAmount.MODERATE), saved.amounts)
        assertSame(saved, saved.confirmPeriodChange(preview, today, confirmRemoval = true))
        assertEquals(3, filled.amounts.size)
    }

    @Test
    fun removingRedundantPeriodAndExtendingCoverageDoNotRequireRemovalConsent() {
        val deletion = filled.previewPeriodChange(overlap.id, null, today)!!
        assertFalse(deletion.requiresConfirmation)
        val saved = filled.confirmPeriodChange(deletion, today)!!
        val extended = main.copy(startDate = first.minusDays(1), endDate = null)
        val edit = saved.previewPeriodChange(main.id, extended, today)!!
        assertFalse(edit.requiresConfirmation)
        assertEquals(filled.copy(periods = listOf(extended)), saved.confirmPeriodChange(edit, today))
    }

    @Test
    fun movingStartOnlyRemovesNewlyUncoveredValues() {
        val unrelated = first.minusDays(2)
        val source = filled.copy(amounts = filled.amounts + (unrelated to BleedingAmount.LIGHT))
        val moved = main.copy(startDate = today)
        val preview = source.previewPeriodChange(main.id, moved, today)!!
        assertEquals(mapOf(first to BleedingAmount.LIGHT), preview.uncovered)
        assertNull(source.confirmPeriodChange(preview, today))
        val saved = source.confirmPeriodChange(preview, today, confirmRemoval = true)!!
        assertEquals(source.amounts - first, saved.amounts)
        assertEquals(listOf(overlap, moved), saved.periods)
        assertSame(saved, saved.confirmPeriodChange(preview, today, confirmRemoval = true))
    }

    @Test
    fun endingAnOngoingPeriodAcrossYearsPreviewsLaterEntries() {
        val newYear = LocalDate.of(2027, 1, 1)
        val eve = newYear.minusDays(1)
        val ongoing = BleedingPeriod("open", eve)
        val source = PeriodRecords(listOf(ongoing))
            .setAmount(eve, BleedingAmount.HEAVY, newYear)!!
            .setAmount(newYear, BleedingAmount.LIGHT, newYear)!!
        val preview = source.previewPeriodChange(ongoing.id, ongoing.copy(endDate = eve), newYear)!!
        assertEquals(mapOf(newYear to BleedingAmount.LIGHT), preview.uncovered)
        val saved = source.confirmPeriodChange(preview, newYear, confirmRemoval = true)!!
        assertEquals(mapOf(eve to BleedingAmount.HEAVY), saved.amounts)
    }

    @Test
    fun changedAmountNewEntryAndLossOfOverlapInvalidateRemovalConsent() {
        val deletion = filled.previewPeriodChange(main.id, null, today)!!
        val edited = filled.setAmount(first, BleedingAmount.HEAVY, today)!!
        assertNull(edited.confirmPeriodChange(deletion, today, confirmRemoval = true))
        val beforeEntry = initial.previewPeriodChange(main.id, null, today)!!
        assertNull(filled.confirmPeriodChange(beforeEntry, today, confirmRemoval = true))
        val withoutOverlap = filled.copy(periods = listOf(main))
        assertNull(withoutOverlap.confirmPeriodChange(deletion, today, confirmRemoval = true))
    }

    @Test
    fun changedOriginalPeriodAndNewCalendarDayInvalidatePreview() {
        val deletion = filled.previewPeriodChange(main.id, null, today)!!
        assertNull(filled.confirmPeriodChange(deletion, tomorrow, confirmRemoval = true))
        val changed = filled.copy(periods = listOf(main.copy(startDate = first.minusDays(1)), overlap))
        assertNull(changed.confirmPeriodChange(deletion, today, confirmRemoval = true))
    }

    @Test
    fun unrelatedEditsArePreservedWhenConfirming() {
        val deletion = filled.previewPeriodChange(main.id, null, today)!!
        val edited = filled.setAmount(leap, BleedingAmount.HEAVY, today)!!
        val saved = edited.confirmPeriodChange(deletion, today, confirmRemoval = true)!!
        assertEquals(mapOf(leap to BleedingAmount.HEAVY), saved.amounts)
    }

    @Test
    fun invalidReplacementAndAmbiguousOrMissingTargetAreRejected() {
        assertNull(initial.previewPeriodChange(main.id, overlap, today))
        assertNull(initial.previewPeriodChange(main.id, main.copy(endDate = tomorrow), today))
        assertNull(initial.previewPeriodChange(main.id, BleedingPeriod(main.id, tomorrow), today))
        assertNull(initial.previewPeriodChange(main.id, main.copy(endDate = first.minusDays(1)), today))
        assertNull(initial.previewPeriodChange("missing", null, today))
        val duplicate = initial.copy(periods = listOf(main, main))
        assertNull(duplicate.previewPeriodChange(main.id, null, today))
    }

    @Test
    fun clockRollbackDoesNotHideAlreadySavedDaysFromPreview() {
        val source = filled.copy(periods = listOf(main.copy(endDate = null)))
        val preview = source.previewPeriodChange(main.id, main.copy(endDate = leap), leap)!!
        assertEquals(mapOf(today to BleedingAmount.SPOTTING), preview.uncovered)
        assertNull(source.confirmPeriodChange(preview, leap))
    }

    @Test
    fun largeRangesNeedOnlySparseDateLookups() {
        val all = BleedingPeriod("all", LocalDate.MIN, LocalDate.MAX)
        val source = filled.copy(periods = listOf(all))
        assertEquals(filled.amounts, source.previewPeriodChange(all.id, null, LocalDate.MAX)!!.uncovered)
    }
}
