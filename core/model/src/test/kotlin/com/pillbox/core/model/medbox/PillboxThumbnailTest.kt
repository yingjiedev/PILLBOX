package com.pillbox.core.model.medbox

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeeklyStats
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.today.MedicationOverview
import com.pillbox.core.model.today.TodayOverview
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 药板缩略图的派生规则。
 *
 * 缩略图同时服务两处：今日页的概览与「可补记的昨天」判断，
 * 因此状态口径必须与药盒页一致（约定 §2.3）。
 */
class PillboxThumbnailTest {

    private val clock = TestClock()
    private val store = InMemoryPillboxStore()
    private val service = PillboxService(clock, store)

    @Test
    fun withoutBoardThereIsNoThumbnail() {
        assertNull(service.thumbnail(clock.today()))
    }

    @Test
    fun slotsDistinguishTakenNotRecordedAndPlanned() {
        // 以基准日第 13 粒开板：板从 2026-11-25 起，12-07 是第 13 粒。
        val board = service.createBoard(clock.today(), 13).value()
        // 12-06 记为已服用。
        service.markTaken(LocalDate.parse("2026-12-06")).value()

        val thumbnail = checkNotNull(service.thumbnail(clock.today()))
        assertEquals(board.id, thumbnail.boardId)
        assertEquals(28, thumbnail.pillCount)
        assertEquals(24, thumbnail.activeCount)
        assertEquals(4, thumbnail.placeboCount)
        assertEquals(13, thumbnail.todayIndex)
        assertEquals(28, thumbnail.slots.size)
        assertEquals(1, thumbnail.takenCount)
        assertEquals(12, thumbnail.unrecordedCount)
        assertEquals(15, thumbnail.plannedCount)

        assertEquals(PillboxThumbnailState.TAKEN, thumbnail.slots[11].state)
        assertEquals(PillboxThumbnailState.NOT_RECORDED, thumbnail.slots[12].state)
        assertEquals(PillboxThumbnailState.PLANNED, thumbnail.slots[13].state)
    }

    @Test
    fun theThumbnailFollowsTheBoardThatContainsTheGivenDate() {
        val first = service.createBoard(clock.today(), 13).value()

        // 换板后的新板：今天落在新板上时，缩略图跟随新板。
        clock.instant = Instant.parse("2026-12-23T02:00:00Z")
        val second = service.startNextBoard(first.id, LocalDate.parse("2026-12-23")).value()

        val thumbnail = checkNotNull(service.thumbnail(clock.today()))
        assertEquals(second.id, thumbnail.boardId)
        assertEquals(1, thumbnail.todayIndex)
        assertEquals(LocalDate.parse("2026-12-23"), thumbnail.startDate)
    }

    @Test
    fun pastSlotsStayWritableWhileTheCurrentBoardIsOpen() {
        service.createBoard(clock.today(), 13).value()

        val thumbnail = checkNotNull(service.thumbnail(clock.today()))
        // 12-06 早于今天且仍在当前板上，可以补记。
        assertTrue(thumbnail.slots[11].writable)
        // 未来的计划日还没到，不能写入。
        assertFalse(thumbnail.slots[13].writable)
    }

    @Test
    fun afterSwitchingBoardsOnlyTheLastDayOfThePreviousBoardStaysWritable() {
        val first = service.createBoard(clock.today(), 13).value()
        // 第一块板的最后一天是 2026-12-22；当天换板后旧板转为只读。
        clock.instant = Instant.parse("2026-12-22T02:00:00Z")
        service.startNextBoard(first.id, LocalDate.parse("2026-12-23")).value()

        val thumbnail = checkNotNull(service.thumbnail(clock.today()))
        assertEquals(first.id, thumbnail.boardId)
        // 12-21 已经不能写入，12-22 当天仍可补记。
        assertFalse(thumbnail.slots[26].writable)
        assertTrue(thumbnail.slots[27].writable)
    }

    @Test
    fun thePreviousBoardOffersNoBackfillCandidateAfterSwitching() {
        val first = service.createBoard(clock.today(), 13).value()
        clock.instant = Instant.parse("2026-12-22T02:00:00Z")
        service.startNextBoard(first.id, LocalDate.parse("2026-12-23")).value()

        val today = clock.today()
        val overview = TodayOverview.of(
            medication = service.summaryOn(today),
            period = PeriodTodaySummary.NoRecord,
            focus = FocusTodaySummary(
                totalSeconds = 0,
                sessionCount = 0,
                running = null,
                carryOver = null,
            ),
            thumbnail = service.thumbnail(today),
            focusWeek = FocusWeeklyStats.summarize(emptyList(), today),
        )

        val medication = overview.medication as MedicationOverview.Scheduled
        // 旧板上更早的漏记日已经不能写入，不给出补记提示。
        assertNull(medication.backfillDate)
    }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun theVersionSignalFollowsStoreChanges() = runTest {
        val versions = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            service.version.collect { versions += it }
        }

        service.createBoard(clock.today(), 13).value()
        service.markTaken(LocalDate.parse("2026-12-07")).value()

        // 写入越多，版本号越大；界面据此重新读取摘要。
        assertTrue("版本号应随写入递增：$versions", versions.size >= 3)
        assertEquals(versions.sorted(), versions)
    }

    private fun <T> com.pillbox.core.model.contract.WriteResult<T>.value() =
        (this as com.pillbox.core.model.contract.WriteResult.Ok).value

    private class TestClock : Clock {
        var instant: Instant = Instant.parse("2026-12-07T02:00:00Z")
        var zone: ZoneId = ZoneId.of("Asia/Shanghai")
        override fun now() = instant
        override fun zone() = zone
    }
}
