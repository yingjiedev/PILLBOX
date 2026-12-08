package com.pillbox.app.navigation

import androidx.compose.ui.test.assertIsDisplayed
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
        compose.onNodeWithText("12/9").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("12/7").performScrollTo().assertIsDisplayed()

        // 选到 12-07 那天，会话详情给出起止时间与时长。
        compose.onNodeWithText("12/7").performScrollTo().performClick()
        compose.onNodeWithText("09:00 – 09:15").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun deletingASessionUpdatesTheWeeklyTotal() {
        launchAt()
        openFocusTab()

        compose.onNodeWithText("本周累计 1 小时 5 分钟").performScrollTo().assertIsDisplayed()

        // 选到 12-07 那天，删掉那一段（15 分钟）。
        compose.onNodeWithText("12/7").performScrollTo().performClick()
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
        compose.onNodeWithText("12/7").performScrollTo().performClick()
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
        compose.onNodeWithText("12/7").performScrollTo().performClick()
        compose.onNodeWithText("删除").performScrollTo().performClick()
        compose.onNodeWithText("确认删除").performClick()

        compose.onNodeWithContentDescription("今日，今日页，查看当天服药、经期和专注摘要")
            .performClick()
        compose.onNodeWithText("本周累计 50 分钟 · 2 段").performScrollTo().assertIsDisplayed()
    }

    /** 切到专注页：底部栏的「专注」入口。 */
    private fun openFocusTab() {
        compose.onNodeWithContentDescription("专注，专注页，查看计时与今日累计").performClick()
    }

    private fun launchAt() {
        // 2026-12-09（周三）：本周为 12-07 至 12-13。
        val clock = FixedClock(Instant.parse("2026-12-09T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val today = clock.today()
        val pillbox = PillboxService(clock, store)
        val period = PeriodService(
            clock = clock,
            store = InMemoryPeriodStore(PeriodRecords()),
        )
        // 本周一 12-07 一段 15 分钟、今天两段 25 分钟：共 65 分钟、3 段。
        val sessions = listOf(
            session("f_1", today.minusDays(2), 9, 0, 15 * 60),
            session("f_2", today, 9, 0, 25 * 60),
            session("f_3", today, 14, 0, 25 * 60),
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
