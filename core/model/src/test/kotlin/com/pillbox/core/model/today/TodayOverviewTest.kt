package com.pillbox.core.model.today

import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeeklyStats
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.medbox.PillboxThumbnailSlot
import com.pillbox.core.model.medbox.PillboxThumbnailState
import com.pillbox.core.model.period.PeriodTodaySummary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 今日页派生规则的测试。
 *
 * 覆盖验收条件里的四种状态：未设置药板、今天没有计划、已服用与跨日补记。
 */
class TodayOverviewTest {

    private val today = LocalDate.parse("2026-12-07")

    @Test
    fun withoutBoardTheMedicationCardOffersSetup() {
        val overview = TodayOverview.of(
            medication = PillTodaySummary.NotConfigured,
            period = PeriodTodaySummary.NoRecord,
            focus = emptyFocus(),
            thumbnail = null,
            focusWeek = emptyWeek(),
        )

        assertEquals(MedicationOverview.NotConfigured, overview.medication)
        assertFalse(overview.medication.canMark)
        assertFalse(overview.medication.canUndo)
        assertNull(overview.medication.backfillDate)
        assertNull(overview.thumbnail)
    }

    @Test
    fun withoutPlanForTodayTheMedicationCardIsReadOnly() {
        val overview = TodayOverview.of(
            medication = PillTodaySummary.NoPlanForToday,
            period = PeriodTodaySummary.NoRecord,
            focus = emptyFocus(),
            thumbnail = null,
            focusWeek = emptyWeek(),
        )

        assertEquals(MedicationOverview.NoPlanToday, overview.medication)
        assertFalse(overview.medication.canMark)
        assertFalse(overview.medication.canUndo)
    }

    @Test
    fun anUnrecordedPillCanBeMarkedButNotUndone() {
        val overview = scheduled(record = PillRecordState.NotRecorded)

        val medication = overview.medication as MedicationOverview.Scheduled
        assertEquals(13, medication.pillIndex)
        assertEquals(PillKind.ACTIVE, medication.pillKind)
        assertEquals(LocalTime.of(21, 0), medication.reminderTime)
        assertTrue(medication.canMark)
        assertFalse(medication.canUndo)
        assertNull(medication.takenAt)
    }

    @Test
    fun aTakenPillCanBeUndoneButNotMarkedAgain() {
        val taken = PillRecordState.Taken(Instant.parse("2026-12-07T01:12:00Z"), 480)
        val medication = scheduled(record = taken).medication as MedicationOverview.Scheduled

        assertFalse(medication.canMark)
        assertTrue(medication.canUndo)
        assertEquals(Instant.parse("2026-12-07T01:12:00Z"), medication.takenAt)
        // 展示时间按写入时的本地偏移还原，而不是按当前时区换算。
        assertEquals(480, medication.offsetMinutes)
    }

    @Test
    fun aClosedBoardIsReadOnly() {
        val medication = scheduled(
            record = PillRecordState.NotRecorded,
            canEdit = false,
        ).medication as MedicationOverview.Scheduled

        assertFalse(medication.canMark)
        assertFalse(medication.canUndo)
    }

    @Test
    fun theLatestMissingDateIsOfferedForBackfill() {
        val medication = scheduled(
            record = PillRecordState.NotRecorded,
            thumbnail = thumbnail(
                takenDates = setOf(LocalDate.parse("2026-12-05")),
                notRecordedDates = setOf(
                    LocalDate.parse("2026-12-04"),
                    LocalDate.parse("2026-12-06"),
                ),
            ),
        ).medication as MedicationOverview.Scheduled

        assertEquals(LocalDate.parse("2026-12-06"), medication.backfillDate)
    }

    @Test
    fun aMissingDateThatCannotBeWrittenIsNotOfferedForBackfill() {
        val medication = scheduled(
            record = PillRecordState.NotRecorded,
            thumbnail = thumbnail(
                takenDates = emptySet(),
                notRecordedDates = setOf(
                    LocalDate.parse("2026-12-04"),
                    LocalDate.parse("2026-12-06"),
                ),
                notWritableDates = setOf(LocalDate.parse("2026-12-06")),
            ),
        ).medication as MedicationOverview.Scheduled

        // 12-06 已经不能写入（换板后旧板只读），只能退回到 12-04。
        assertEquals(LocalDate.parse("2026-12-04"), medication.backfillDate)
    }

    @Test
    fun nothingIsOfferedForBackfillWhenEveryMissingDateIsReadOnly() {
        val medication = scheduled(
            record = PillRecordState.NotRecorded,
            thumbnail = thumbnail(
                takenDates = emptySet(),
                notRecordedDates = setOf(LocalDate.parse("2026-12-06")),
                notWritableDates = setOf(LocalDate.parse("2026-12-06")),
            ),
        ).medication as MedicationOverview.Scheduled

        assertNull(medication.backfillDate)
    }

    @Test
    fun todayIsNeverOfferedForBackfill() {
        val medication = scheduled(
            record = PillRecordState.NotRecorded,
            thumbnail = thumbnail(
                takenDates = emptySet(),
                notRecordedDates = setOf(today),
            ),
        ).medication as MedicationOverview.Scheduled

        assertNull(medication.backfillDate)
    }

    @Test
    fun focusCanStartOnlyWithoutARunningSession() {
        val idle = emptyFocus()
        assertTrue(idle.canStart)

        val running = idle.copy(
            running = com.pillbox.core.model.focus.RunningSession(
                id = "f_run",
                date = LocalDate.of(2026, 12, 7),
                startedAt = Instant.parse("2026-12-07T01:30:00Z"),
                elapsedSeconds = 120,
                state = com.pillbox.core.model.focus.RunningState.RUNNING,
            ),
        )
        assertFalse(running.canStart)
    }

    private fun scheduled(
        record: PillRecordState,
        canEdit: Boolean = true,
        thumbnail: PillboxThumbnail? = null,
    ): TodayOverview = TodayOverview.of(
        medication = PillTodaySummary.Configured(
            com.pillbox.core.model.medbox.PillState(
                boardId = "brd_a",
                pillIndex = 13,
                pillKind = PillKind.ACTIVE,
                planDate = today,
                record = record,
                reminderTime = LocalTime.of(21, 0),
                canEditRecord = canEdit,
            ),
        ),
        period = PeriodTodaySummary.NoRecord,
        focus = emptyFocus(),
        thumbnail = thumbnail,
        focusWeek = emptyWeek(),
    )

    private fun thumbnail(
        takenDates: Set<LocalDate>,
        notRecordedDates: Set<LocalDate>,
        notWritableDates: Set<LocalDate> = emptySet(),
    ): PillboxThumbnail {
        val slots = (notRecordedDates + takenDates).map { date ->
            PillboxThumbnailSlot(
                index = 1,
                date = date,
                kind = PillKind.ACTIVE,
                state = if (date in takenDates) {
                    PillboxThumbnailState.TAKEN
                } else {
                    PillboxThumbnailState.NOT_RECORDED
                },
                writable = date !in notWritableDates,
            )
        }
        return PillboxThumbnail(
            boardId = "brd_a",
            startDate = today.minusDays(30),
            endDate = today.plusDays(10),
            pillCount = 28,
            activeCount = 24,
            todayIndex = 13,
            slots = slots,
        )
    }

    private fun emptyFocus() = FocusTodaySummary(
        totalSeconds = 0,
        sessionCount = 0,
        running = null,
        carryOver = null,
    )

    /** 没有任何会话的一周。 */
    private fun emptyWeek() = FocusWeeklyStats.summarize(emptyList(), today)
}
