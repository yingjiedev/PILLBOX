package com.pillbox.core.model.today

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeeklyStats
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.navigation.PillboxRoute
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.store.StorageState
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class YesterdayReviewTest {
    private val clock = object : Clock {
        var instant = Instant.parse("2028-01-01T01:00:00Z")
        var location = ZoneId.of("Asia/Shanghai")
        override fun now() = instant
        override fun zone() = location
    }
    private val today = clock.today()
    private val yesterday = today.minusDays(1)
    private val earlier = today.minusDays(2)
    private val board = PillBoard("a", today.minusDays(12), createdAt = Instant.EPOCH)
    private val store = InMemoryPillboxStore(PillboxRecords(listOf(board), board.id))
    private val service = PillboxService(clock, store)

    @Test
    fun unconfiguredFirstDayAndGapsNeverSubstituteAnEarlierDateForYesterday() {
        store.clear()
        assertEquals(YesterdayReview(), service.yesterdayReview(today))
        val first = board.copy(startDate = today)
        store.save(PillboxRecords(listOf(first), first.id))
        assertEquals(YesterdayReview(), service.yesterdayReview(today))
        val previous = board.copy(id = "previous", startDate = earlier.minusDays(27))
        store.save(PillboxRecords(listOf(previous, first), first.id))
        assertEquals(YesterdayReview(earlierDate = earlier), service.yesterdayReview(today))
    }

    @Test
    fun continuousNewYearRolloverRoutesToThePreviousBoardWithoutMovingAnyRecords() {
        clock.instant = Instant.parse("2027-12-31T15:59:59Z")
        store.clear()
        val previous = (service.createBoard(yesterday, 28, continuous = true) as WriteResult.Ok).value
        clock.instant = clock.instant.plusSeconds(1)
        assertTrue(service.rollContinuous() is WriteResult.Ok)
        assertEquals(1, service.boardView(null).todaySlot?.index)
        val before = store.records.value
        val review = service.yesterdayReview(today)
        assertEquals(earlier, review.earlierDate)
        val prompt = checkNotNull(review.prompt)
        assertEquals(YesterdayPrompt(previous.id, yesterday), prompt)
        val target = checkNotNull(service.yesterdayTarget(prompt, clock.today()))
        assertEquals("pillbox/date/2027-12-31", PillboxRoute.pillboxDate(target))
        val view = service.boardView(target)
        assertEquals(previous.id, view.board?.id)
        assertTrue(view.hasRequestedDate)
        assertTrue(view.slots.single { it.date == target }.editable)
        assertSame(before, store.records.value)
    }

    @Test
    fun leapDayIsEligibleThroughTheInclusiveCutoffEvenWhenTodayHasNoPlan() {
        clock.instant = Instant.parse("2028-03-01T01:00:00Z")
        val leap = LocalDate.of(2028, 2, 29)
        val ended = board.copy(startDate = leap.minusDays(4), lastPlannedDate = leap)
        store.save(PillboxRecords(listOf(ended), ended.id))
        assertEquals(PillTodaySummary.NoPlanForToday, service.todaySummary())
        assertEquals(YesterdayPrompt(board.id, leap), service.yesterdayReview(clock.today()).prompt)
        store.save(PillboxRecords(listOf(ended.copy(lastPlannedDate = leap.minusDays(1))), ended.id))
        assertEquals(YesterdayReview(earlierDate = leap.minusDays(1)), service.yesterdayReview(clock.today()))
    }

    @Test
    fun explicitNotTakenAndTakenBothDismissThePromptAndUndoReevaluatesYesterday() {
        val prompt = checkNotNull(service.yesterdayReview(today).prompt)
        assertTrue(service.markNotTaken(board.id, yesterday) is WriteResult.Ok)
        assertEquals(YesterdayReview(earlierDate = earlier), service.yesterdayReview(today))
        assertNull(service.yesterdayTarget(prompt, today))
        assertTrue(service.undo(board.id, yesterday) is WriteResult.Ok)
        assertEquals(prompt, service.yesterdayReview(today).prompt)
        val actual = OffsetDateTime.parse("2028-01-01T00:02:00+08:00")
        assertTrue(service.recordTaken(board.id, yesterday, actual) is WriteResult.Ok)
        assertNull(service.yesterdayReview(today).prompt)
        assertNull(service.yesterdayTarget(prompt, today))
        assertEquals(yesterday, store.records.value.logs.single().date)
        assertTrue(service.undo(board.id, yesterday) is WriteResult.Ok)
        assertTrue(service.markTaken(today) is WriteResult.Ok)
        assertEquals(prompt, service.yesterdayReview(today).prompt)
    }

    @Test
    fun ignoringOneBoardAndDayDoesNotMarkItOrHideADifferentBoardOrDate() {
        val before = store.records.value
        val prompt = checkNotNull(service.yesterdayReview(today).prompt)
        val key = prompt.ignoreKey
        assertEquals(YesterdayReview(earlierDate = earlier), service.yesterdayReview(today, key))
        assertNull(service.yesterdayTarget(prompt, today, key))
        assertSame(before, store.records.value)
        val tomorrow = today.plusDays(1)
        assertEquals(YesterdayPrompt(board.id, today), service.yesterdayReview(tomorrow, key).prompt)
        assertNull(service.yesterdayTarget(prompt, tomorrow))
        val replacement = board.copy(id = "replacement")
        store.save(PillboxRecords(listOf(replacement), replacement.id))
        assertEquals(YesterdayPrompt(replacement.id, yesterday), service.yesterdayReview(today, key).prompt)
        assertNull(service.yesterdayTarget(prompt, today))
    }

    @Test
    fun changingTimeZonesInvalidatesTheRenderedTargetWithoutRewritingLocalDates() {
        val prompt = checkNotNull(service.yesterdayReview(clock.today()).prompt)
        val before = store.records.value
        clock.location = ZoneId.of("America/Los_Angeles")
        assertEquals(yesterday, clock.today())
        assertNull(service.yesterdayTarget(prompt, clock.today()))
        assertEquals(earlier, service.yesterdayReview(clock.today(), prompt.ignoreKey).prompt?.date)
        assertSame(before, store.records.value)
    }

    @Test
    fun usesExactDailySummaryAndRejectsStaleOrUnavailableSnapshots() {
        val requested = mutableListOf<LocalDate>()
        val progress = MutableStateFlow(StorageState.SAVED)
        val source = object : PillboxModule by service {
            override val storageState = progress
            override fun summaryOn(date: LocalDate): PillTodaySummary {
                requested += date
                return service.summaryOn(today)
            }
        }
        assertNull(source.yesterdayReview(today).prompt)
        assertEquals(listOf(yesterday), requested)
        for (state in StorageState.entries.filterNot { it == StorageState.SAVED }) {
            progress.value = state
            assertEquals(YesterdayReview(), source.yesterdayReview(today))
            assertNull(source.yesterdayTarget(YesterdayPrompt(board.id, yesterday), today))
        }
        assertEquals(listOf(yesterday), requested)
        assertEquals(YesterdayReview(), service.yesterdayReview(LocalDate.MIN))
    }

    @Test
    fun historyEntryNeverRepeatsIgnoredYesterdayAndSkipsEarlierConfirmedDays() {
        fun overview(review: YesterdayReview?) = TodayOverview.of(
            medication = service.summaryOn(today),
            period = PeriodTodaySummary.NoRecord,
            focus = FocusTodaySummary(0, 0, null),
            thumbnail = service.thumbnail(today),
            focusWeek = FocusWeeklyStats.summarize(emptyList(), today),
            yesterdayReview = review,
        )
        assertEquals(yesterday, overview(null).backfillDate)
        assertTrue(service.markNotTaken(board.id, earlier) is WriteResult.Ok)
        val shown = overview(service.yesterdayReview(today))
        assertEquals(earlier.minusDays(1), shown.backfillDate)
        val key = checkNotNull(shown.yesterdayPrompt).ignoreKey
        val ignored = overview(service.yesterdayReview(today, key))
        assertNull(ignored.yesterdayPrompt)
        assertEquals(shown.backfillDate, ignored.backfillDate)
        val twoDays = board.copy(startDate = yesterday)
        store.save(PillboxRecords(listOf(twoDays), twoDays.id))
        assertNull(overview(service.yesterdayReview(today, key)).backfillDate)
    }
}
