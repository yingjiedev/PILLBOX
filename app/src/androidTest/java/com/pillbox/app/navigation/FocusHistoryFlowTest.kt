package com.pillbox.app.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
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

        compose.onNodeWithText("周统计").performScrollTo().assertIsDisplayed()
        // 本周三段已完成会话，共 65 分钟。
        compose.onNodeWithText("本周累计 1 小时 5 分钟").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun showsTheWeekBoundaryAndCountingRules() {
        launchAt()
        openFocusTab()

        // 周起始日为周一：这一周是 12-07 至 12-13。
        compose.onNodeWithText("12 月 7 日 至 12 月 13 日").performScrollTo().assertIsDisplayed()
        // 口径说明写在页面上，不只写在文档里。
        compose.onNodeWithText(
            "周一为一周的开始，共七天。跨午夜的一段会话整段计入开始日，" +
                "不在周日与周一之间拆分；已取消的会话不计入。",
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun listsHistoryDatesAndSessionDetails() {
        launchAt()
        openFocusTab()

        compose.onNodeWithText("历史会话").performScrollTo().assertIsDisplayed()
        // 有记录的日期按倒序列出。
        scrollToHistoryDates()
        compose.onNodeWithText("12/9").assertIsDisplayed()
        compose.onNodeWithText("12/7").assertIsDisplayed()

        // 选到 12-07 那天，会话详情给出起止时间与时长。
        selectHistoryDate("12/7")
        compose.onNodeWithText("09:00 – 09:15").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun deletingASessionUpdatesTheWeeklyTotal() {
        launchAt()
        openFocusTab()

        compose.onNodeWithText("本周累计 1 小时 5 分钟").performScrollTo().assertIsDisplayed()

        // 选到 12-07 那天，删掉那一段（15 分钟）。
        selectHistoryDate("12/7")
        compose.onNodeWithText("删除").performScrollTo().performClick()
        compose.onNodeWithText("确认删除").performClick()

        // 合计重算为剩下的 50 分钟。
        compose.onNodeWithText("本周累计 50 分钟").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editingASessionUpdatesTheWeeklyTotal() {
        launchAt()
        openFocusTab()

        // 选到 12-07 那天（15 分钟），把它更正成 45 分钟。
        selectHistoryDate("12/7")
        compose.onNodeWithText("更正").performScrollTo().performClick()
        compose.onNodeWithText("15").performScrollTo().performTextReplacement("45")
        compose.onNodeWithText("保存").performClick()

        // 15 → 45 分钟，本周合计从 65 分钟变成 95 分钟。
        compose.onNodeWithText("本周累计 1 小时 35 分钟").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theTodayPageFollowsTheWeeklyTotalAfterADeletion() {
        launchAt()

        // 今日页的专注卡显示本周合计。
        compose.onNodeWithText("本周累计 1 小时 5 分钟 · 3 段").performScrollTo().assertIsDisplayed()

        // 在专注页删掉一段后回到今日页，合计同步更新。
        openFocusTab()
        selectHistoryDate("12/7")
        compose.onNodeWithText("删除").performScrollTo().performClick()
        compose.onNodeWithText("确认删除").performClick()

        compose.onNodeWithContentDescription("今日，今日页，查看当天服药、经期和专注摘要")
            .performClick()
        compose.onNodeWithText("本周累计 50 分钟 · 2 段").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun allRecordedDatesStayReachable() {
        // 20 个有记录的日期都在同一条横向列表里，较早的日期不能被截断掉。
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

        // 最早的那个日期也在列表里：先滚到卡片，再在横向列表里滚到它，说明它没有被截断掉。
        // 用精确匹配，避免与 1/10、1/11 等同月日期混淆。
        compose.onNodeWithTag("focus-history-dates")
            .performScrollTo()
            .performScrollToNode(hasText("1/1", substring = false))
        // 选中后能看到那一段会话的明细。
        compose.onNodeWithText("1/1", substring = false).assertIsDisplayed().performClick()
        compose.onNodeWithText("09:00 – 09:15").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aCancelledSessionCanBeDeleted() {
        // 已取消的会话不能更正，但可以删除：界面上要有删除入口。
        val cancelled = session("f_c", LocalDate.of(2026, 12, 7), 9, 0, 10 * 60)
            .copy(status = FocusStatus.CANCELLED)
        launchWith(listOf(cancelled))
        openFocusTab()

        selectHistoryDate("12/7")
        // 没有「更正」入口，但有「删除」。
        compose.onNodeWithText("更正").assertDoesNotExist()
        compose.onNodeWithText("删除").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("删除").performScrollTo().performClick()
        compose.onNodeWithText("确认删除").performClick()

        // 删掉后没有记录了，历史卡回到空状态。
        compose.onNodeWithText("完成一段专注后，这里会按日期列出历史记录。")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editingOnlyTheDateKeepsAShortSession() {
        // 不足一分钟的会话：只改归属日时保留原时长，不能被整分钟截断或卡住保存。
        val short = session("f_s", LocalDate.of(2026, 12, 7), 9, 0, 45)
        launchWith(listOf(short))
        openFocusTab()

        compose.onNodeWithText("12/7").performScrollTo().performClick()
        compose.onNodeWithText("更正").performScrollTo().performClick()
        compose.onNodeWithText("2026-12-07").performTextReplacement("2026-12-08")
        compose.onNodeWithText("保存").performClick()

        // 保存成功：会话移到 12/8，仍然列在那里。
        compose.onNodeWithText("12/8").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("这一天还没有会话。").assertDoesNotExist()
    }

    /** 把历史日期列表滚到页面可见区域内；横向列表自己不会替页面向下滚动。 */
    private fun scrollToHistoryDates() {
        compose.onNodeWithTag("focus-history-dates").performScrollTo()
    }

    /** 选历史日期：先把列表滚到可见处，再在列表里滚到该日期并点选。 */
    private fun selectHistoryDate(label: String) {
        scrollToHistoryDates()
        compose.onNodeWithTag("focus-history-dates")
            .performScrollToNode(hasText(label, substring = false))
        compose.onNodeWithText(label, substring = false).performClick()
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
