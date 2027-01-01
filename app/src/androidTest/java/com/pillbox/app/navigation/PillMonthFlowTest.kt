package com.pillbox.app.navigation

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.feature.medbox.MedboxScreen
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PillMonthFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val store = InMemoryPillboxStore()

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()

    @Test
    fun previousBoardEditsRefreshCountsAndKeepTheSelectedMonth() {
        launch()
        show("已记录 0 天 · 未记录 24 天")
        show("未来计划 7 天")
        tap("上个月")
        compose.onNodeWithContentDescription("选择药盒回顾年月，2026 年 11 月").performScrollTo().assertIsDisplayed()
        tap("查看计划日历")
        day("2026-11-25，活性片，第 1 粒，未记录").performClick()
        show("2026年11月25日")
        compose.onNodeWithText("补记服药").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("实际服用时间").performScrollTo().performTextReplacement("09:03")
        compose.onNodeWithText("保存记录").performClick()
        val first = store.records.value.logs.single()
        compose.onNodeWithText("更正时间").performClick()
        compose.onNodeWithText("实际服用时间").performScrollTo().performTextReplacement("09:04")
        compose.onNodeWithText("保存记录").performClick()
        show("实际服用 2026-11-25 09:04:00")
        assertEquals(first.id, store.records.value.logs.single().id)
        compose.onNodeWithText("关闭").performClick()
        show("已记录 1 天 · 未记录 5 天")
        day("2026-11-25，活性片，第 1 粒，已服用").performClick()
        tap("撤销记录")
        compose.onNodeWithText("补记服药").assertIsDisplayed()
        assertEquals(0, store.records.value.logs.size)
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithContentDescription("选择药盒回顾年月，2026 年 11 月").performScrollTo().assertIsDisplayed()
        show("已记录 0 天 · 未记录 6 天")
        tap("上个月")
        show("这个月没有服药计划。")
        tap("回到本月")
        day("2026-12-22，安慰剂，第 28 粒，未记录").performClick()
        compose.onNodeWithText("第 28 粒 · 安慰剂").assertIsDisplayed()
        compose.onNodeWithText("补记服药").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
        tap("下个月")
        compose.onNodeWithContentDescription("选择药盒回顾年月，2027 年 1 月").performScrollTo().assertIsDisplayed()
        show("未来计划 19 天")
    }

    @Test
    fun previousBoardDraftSurvivesTheCalendarRollingIntoJanuary() {
        val clock = FixedClock(Instant.parse("2027-01-01T00:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val service = PillboxService(clock, store)
        val today = mutableStateOf(LocalDate.parse("2026-12-31"))
        service.createBoard(LocalDate.parse("2026-12-22"), 28)
        service.startNextBoard(store.records.value.boards.single().id, LocalDate.parse("2026-12-23"))
        compose.setContent {
            PillboxTheme {
                MedboxScreen(
                    view = service.boardView(null, today.value), module = service, clock = clock,
                    today = today.value, requestedDate = null, onOpenDate = {}, onOpenCurrentBoard = {},
                )
            }
        }
        tap("查看计划日历")
        day("2026-12-01，活性片，第 7 粒，未记录").performClick()
        compose.onNodeWithText("补记服药").performClick()
        compose.onNodeWithText("实际服用时间").performScrollTo().performTextReplacement("21:17")
        compose.runOnIdle { today.value = today.value.plusDays(1) }
        show("归属计划 2026-12-01 · 第 7 粒")
        compose.onNodeWithText("保存记录").performClick()
        show("实际服用 2026-12-01 21:17:00")
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithContentDescription("选择药盒回顾年月，2027 年 1 月").performScrollTo().assertIsDisplayed()
        assertEquals(LocalDate.parse("2026-12-01"), store.records.value.logs.single().date)
    }

    @Test
    fun backfillMarkAndUndoRefreshMonthAndToday() {
        launch()
        tap("查看计划日历")
        day("2026-12-23，活性片，第 1 粒，未记录").performClick()
        compose.onNodeWithText("补记服药").performClick()
        compose.onNodeWithText("实际服用时间").performScrollTo().performTextReplacement("08:15")
        compose.onNodeWithText("保存记录").performClick()
        show("实际服用 2026-12-23 08:15:00")
        compose.onNodeWithText("关闭").performClick()
        show("已记录 1 天 · 未记录 23 天")
        day("2026-12-24，活性片，第 2 粒，未记录").performClick()
        show("计划日期 2026-12-24")
        compose.onNodeWithText("标记已服用").performClick()
        compose.onNodeWithText("关闭").performClick()
        show("已记录 2 天 · 未记录 22 天")
        day("2026-12-24，活性片，第 2 粒，已服用").performClick()
        tap("撤销记录")
        compose.onNodeWithText("关闭").performClick()
        show("已记录 1 天 · 未记录 23 天")
        openTab(PillboxTab.TODAY)
        show("今日未记录")
        show("标记已服用")
        assertEquals(23, store.records.value.logs.single().date.dayOfMonth)
    }

    @Test
    fun reminderSummaryTracksTimeChangesWithoutReopeningTheBoard() {
        val service = launch()
        show("未设置")
        compose.runOnIdle { service.updateReminder(true, LocalTime.of(20, 0)) }
        show("20:00")
        compose.runOnIdle { service.updateReminder(true, LocalTime.of(21, 0)) }
        show("21:00")
        compose.onNodeWithText("20:00").assertDoesNotExist()
        compose.runOnIdle { service.updateReminder(false, null) }
        show("提醒已关闭")
        show("21:00")
    }

    private fun day(label: String): SemanticsNodeInteraction {
        // 先滚动外层页面，再横向定位大字号下的日期。
        show("点有计划的日期查看药片详情。")
        return compose.onNodeWithContentDescription("计划日 $label")
            .performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    private fun show(label: String) = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()

    private fun tap(label: String) = show(label).performClick()

    private fun launch(): PillboxService {
        val clock = FixedClock(Instant.parse("2026-12-24T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val pillbox = PillboxService(clock, store)
        pillbox.createBoard(clock.today().minusDays(2), 28)
        pillbox.startNextBoard(store.records.value.boards.single().id, clock.today().minusDays(1))
        val period = PeriodService(clock, InMemoryPeriodStore())
        val focus = FocusService(clock, InMemoryFocusStore())
        compose.setContent {
            PillboxTheme { PillboxApp(app.storage, pillbox, period, focus, clock) }
        }
        openTab(PillboxTab.MEDBOX)
        return pillbox
    }

    private fun openTab(tab: PillboxTab) {
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
    }
}
