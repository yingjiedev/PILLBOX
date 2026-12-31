package com.pillbox.app.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 专注页的周统计与历史会话。
 *
 * 覆盖 Issue #12 的验收条件：每周累计时长与会话数、历史日期与会话详情、
 * 修改或删除会话后周统计与今日页同步更新。
 */
@RunWith(AndroidJUnit4::class)
class FocusHistoryFlowTest {

    @get:Rule
    val compose = createComposeRule()

    private val store = InMemoryPillboxStore(
        PillboxRecords(
            reminderSettings = ReminderSettings(enabled = true, time = LocalTime.of(21, 0)),
        ),
    )

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()

    @Test
    fun showsTheWeeklyTotalAndSessionCount() {
        launchAt()
        openFocusTab()

        compose.onNodeWithText("专注回顾").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("周").assertIsSelected()
        // 本周三段已完成会话，共 65 分钟。
        compose.assertWeekTotal("1 小时 5 分钟", 3, 2)
    }

    @Test
    fun showsTheWeekBoundaryAndCountingRules() {
        launchAt()
        openFocusTab()

        // 周起始日为周一：这一周是 12-07 至 12-13。
        compose.onNodeWithText("12月7日 – 12月13日").performScrollTo().assertIsDisplayed()
        compose.reviewControl("统计说明").performClick()
        compose.onNodeWithText("每周从周一开始。跨天、跨周或跨月的专注，时长都计入开始日。").assertIsDisplayed()
        compose.onNodeWithText("只统计已完成的专注，同一天完成多段只算一个活跃日。").assertIsDisplayed()
        compose.onNodeWithText("知道了").performClick()
    }

    @Test
    fun listsHistoryDatesAndSessionDetails() {
        launchAt()
        openFocusTab()

        // 默认显示本周内最近一天。切换日期后只展示选中日，再点同一天折叠。
        compose.reviewControl("2026年12月9日").assertIsSelected()
        compose.assertReviewSession("14:00 – 14:25", "25 分钟")
        val monday = compose.reviewControl("2026年12月7日")
        monday.assertIsNotSelected().performClick().assertIsSelected()
        compose.reviewSession("14:00 – 14:25", "25 分钟").assertDoesNotExist()
        compose.assertReviewSession("09:00 – 09:15", "15 分钟")
        monday.performScrollTo().performClick().assertIsNotSelected()
        compose.reviewSession("09:00 – 09:15", "15 分钟").assertDoesNotExist()
    }

    @Test
    fun deletingASessionUpdatesTheWeeklyTotal() {
        launchAt()
        openFocusTab()

        compose.assertWeekTotal("1 小时 5 分钟", 3, 2)

        // 选到 12-07 那天，删掉那一段（15 分钟）。
        compose.reviewControl("2026年12月7日").performClick()
        compose.openSessionMenu("09:00 – 09:15")
        compose.onNodeWithText("删除").performClick()
        compose.onNodeWithText("确认删除").performClick()

        // 合计重算为剩下的 50 分钟。
        compose.assertWeekTotal("50 分钟", 2, 1)
        compose.reviewControl("2026年12月9日").assertIsSelected()
    }

    @Test
    fun editingASessionUpdatesTheWeeklyTotal() {
        launchAt()
        openFocusTab()

        // 选到 12-07 那天（15 分钟），把它更正成 45 分钟。
        compose.reviewControl("2026年12月7日").performClick()
        compose.openSessionMenu("09:00 – 09:15")
        compose.onNodeWithText("更正").performClick()
        compose.onNode(hasSetTextAction() and hasText("15")).performTextReplacement("45")
        compose.onNodeWithText("保存").performClick()

        // 15 → 45 分钟，本周合计从 65 分钟变成 95 分钟。
        compose.assertWeekTotal("1 小时 35 分钟", 3, 2)
    }

    @Test
    fun theTodayPageFollowsTheWeeklyTotalAfterADeletion() {
        launchAt()

        // 今日页的专注卡显示本周合计。
        compose.onNodeWithText("本周累计 1 小时 5 分钟 · 3 段").performScrollTo().assertIsDisplayed()

        // 在专注页删掉一段后回到今日页，合计同步更新。
        openFocusTab()
        compose.reviewControl("2026年12月7日").performClick()
        compose.openSessionMenu("09:00 – 09:15")
        compose.onNodeWithText("删除").performClick()
        compose.onNodeWithText("确认删除").performClick()

        compose.onNodeWithContentDescription("今日，今日页，查看当天服药、经期和专注摘要")
            .performClick()
        compose.onNodeWithText("本周累计 50 分钟 · 2 段").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun allRecordedDatesStayReachable() {
        // 20 个有记录的日期分布在多周，较早的日期也要能直接定位。
        val sessions = (0 until 20).map { index ->
            session(
                "f_old_$index",
                LocalDate.of(2026, 1, 1).plusDays(index.toLong()),
                9,
                0,
                15 * 60,
            )
        }
        launchAt(sessions)
        openFocusTab()

        compose.onNodeWithText("定位日期").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("20260101")
        compose.onNodeWithText("定位").performClick()
        compose.reviewControl("2026年1月1日").assertIsSelected()
        compose.assertReviewSession("09:00 – 09:15", "15 分钟")
        compose.reviewControl("下一周").performClick()
        compose.reviewControl("2026年1月11日").assertIsSelected()
    }

    @Test
    fun aCancelledSessionCanBeDeleted() {
        // 已取消的会话不能更正，但可以删除：界面上要有删除入口。
        val cancelled = session("f_c", LocalDate.of(2026, 12, 7), 9, 0, 10 * 60)
            .copy(status = FocusStatus.CANCELLED)
        launchWith(listOf(cancelled))
        openFocusTab()

        compose.reviewControl("2026年12月7日").assertIsSelected()
        compose.selectReviewTab("月")
        compose.reviewControl("2026年12月7日").assertIsSelected()
        compose.openSessionMenu("09:00 – 09:10")
        // 没有「更正」入口，但有「删除」。
        compose.onNodeWithText("更正").assertDoesNotExist()
        compose.onNodeWithText("删除").assertIsDisplayed().performClick()
        compose.onNodeWithText("确认删除").performClick()

        // 取消记录本来就不参与统计，删除后明细应消失，周视图也应回到空状态。
        compose.reviewControl("2026年12月7日").assertIsNotSelected()
        compose.onNodeWithContentDescription("更多操作，09:00 – 09:10").assertDoesNotExist()
        compose.selectReviewTab("周")
        compose.onNodeWithText("还没有历史记录")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun zeroSecondSessionRemainsDistinctFromAnEmptyOrFutureDay() {
        launchWith(listOf(session("zero", LocalDate.of(2026, 12, 7), 9, 0, 0)))
        openFocusTab()

        compose.assertWeekTotal("0 秒", 1, 1)
        compose.assertReviewSession("09:00 – 09:00", "0 秒")
        compose.reviewControl("2026年12月8日").performClick().assertIsSelected()
        compose.reviewSession("09:00 – 09:00", "0 秒").assertDoesNotExist()
        compose.reviewControl("2026年12月10日").assertIsNotEnabled()
        compose.selectReviewTab("月")
        compose.assertMonthTotal("0 秒", 1, 1)
        compose.reviewControl("2026年12月10日").assertIsNotEnabled()
        compose.reviewControl("2026年12月7日").assertIsSelected()
        compose.selectReviewTab("周")
        compose.reviewControl("2026年12月8日").assertIsSelected()
    }

    @Test
    fun editingOnlyTheDateKeepsAShortSession() {
        // 不足一分钟的会话：只改归属日时保留原时长，不能被整分钟截断或卡住保存。
        val short = session("f_s", LocalDate.of(2026, 12, 7), 9, 0, 45)
        launchWith(listOf(short))
        openFocusTab()

        compose.openSessionMenu("09:00 – 09:00")
        compose.onNodeWithText("更正").performClick()
        compose.onNodeWithText("2026-12-07").performTextReplacement("2026-12-08")
        compose.onNodeWithText("保存").performClick()

        // 保存成功：会话移到 12/8，仍然列在那里。
        compose.reviewControl("2026年12月8日").assertIsSelected()
        compose.assertReviewSession("09:00 – 09:00", "45 秒")
        compose.assertWeekTotal("45 秒", 1, 1)
    }

    /** 切到专注页：底部栏的「专注」入口。 */
    private fun openFocusTab() {
        compose.onNodeWithContentDescription("专注，专注页，查看计时与今日累计").performClick()
    }

    private fun launchAt(extraSessions: List<FocusSession> = emptyList()) {
        // 2026-12-09（周三）：本周为 12-07 至 12-13。
        // 本周一 12-07 一段 15 分钟、今天两段 25 分钟：共 65 分钟、3 段。
        launchWith(
            listOf(
                session("f_1", LocalDate.of(2026, 12, 7), 9, 0, 15 * 60),
                session("f_2", LocalDate.of(2026, 12, 9), 9, 0, 25 * 60),
                session("f_3", LocalDate.of(2026, 12, 9), 14, 0, 25 * 60),
            ) + extraSessions,
        )
    }

    /** 用给定的会话集合启动；集合里只有这些会话。 */
    private fun launchWith(sessions: List<FocusSession>) {
        val clock = FixedClock(Instant.parse("2026-12-09T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val pillbox = PillboxService(clock, store)
        val period = PeriodService(
            clock = clock,
            store = InMemoryPeriodStore(PeriodRecords()),
        )
        val focus = FocusService(clock, InMemoryFocusStore(sessions))
        compose.setContent { PillboxTheme { PillboxApp(app.storage, pillbox, period, focus, clock) } }
    }

    private fun session(
        id: String,
        date: LocalDate,
        hour: Int,
        minute: Int,
        activeSeconds: Int,
    ): FocusSession {
        val startedAt = SampleData.at(date.year, date.monthValue, date.dayOfMonth, hour, minute)
        return FocusSession(
            id = id,
            date = date,
            startedAt = startedAt,
            offsetMinutes = 480,
            endedAt = startedAt.plusSeconds(activeSeconds.toLong()),
            activeSeconds = activeSeconds,
            status = FocusStatus.COMPLETED,
        )
    }
}
