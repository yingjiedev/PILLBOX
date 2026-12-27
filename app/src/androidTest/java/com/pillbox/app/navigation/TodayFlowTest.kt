package com.pillbox.app.navigation

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.app.reminder.ReminderIntents
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.MedicationGuidance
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
import java.time.OffsetDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 今日页的关键流程。
 *
 * 覆盖 Issue #9 的验收条件：打卡与撤销、三类摘要、加号入口与药板缩略图入口。
 */
@RunWith(AndroidJUnit4::class)
class TodayFlowTest {

    @get:Rule
    val compose = createComposeRule()

    private val store = InMemoryPillboxStore(
        PillboxRecords(
            reminderSettings = ReminderSettings(enabled = true, time = LocalTime.of(21, 0)),
        ),
    )

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()
    private val pendingDate = mutableStateOf<LocalDate?>(null)

    @Test
    fun withoutBoardTheTodayPageOffersSetup() {
        launchAt("2026-12-07T02:00:00Z")
        compose.onNodeWithText("还没有设置药板").assertIsDisplayed()
        compose.onNodeWithText("去设置药板").assertIsDisplayed()
        // 未建药板时不显示药板缩略图。
        compose.onNodeWithText("实心圆点：已服用　空心圆点：未记录　方块：计划中　粗边框：今天")
            .assertDoesNotExist()
    }

    @Test
    fun earlierDoseDisplaysActualTimeIndependentlyOfReminder() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13, setup = ::seedS4)
        compose.onNodeWithText("活性片 · 21:00 提醒").performScrollTo().assertIsDisplayed()
        val tab = PillboxTab.MEDBOX
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
        compose.onNodeWithContentDescription("第 12 粒，2026-12-06，活性片，已服用")
            .performScrollTo().performClick()
        compose.onNodeWithText("实际服用 2026-12-06 08:15:00").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun marksAndUndoesTodaysPillFromTheTodayPage() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13, setup = ::seedS4)
        val initialLogs = store.records.value.logs
        val today = LocalDate.parse("2026-12-07")

        compose.onNodeWithText("第 13 粒").assertIsDisplayed()
        compose.onNodeWithText("未记录").assertIsDisplayed()
        compose.onNodeWithText("活性片 · 21:00 提醒").assertIsDisplayed()

        compose.onNodeWithText("标记已服用").performScrollTo().performTouchInput { doubleClick() }
        compose.onNodeWithText("已服用 ✓").assertHasNoClickAction()
        compose.onNodeWithText("已服用").performScrollTo().assertIsDisplayed()
        assertEquals(1, store.records.value.logs.count { it.date == today })
        compose.onNodeWithText("自 2026-12-06").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("25 分钟").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("撤销记录").performScrollTo().performClick()
        compose.onNodeWithText("未记录").performScrollTo().assertIsDisplayed()
        assertEquals(initialLogs, store.records.value.logs)
        tap("标记已服用")
        assertEquals(1, store.records.value.logs.count { it.date == today })
    }

    @Test
    fun reminderAfterReturningFromBackfillMarksOnlyTodaysPill() {
        val pillbox = launchAt("2026-12-07T13:00:00Z", startingIndex = 13, setup = ::seedS4)
        val initialLogs = store.records.value.logs
        val backfill = compose.onNodeWithText("2026 年 12 月 5 日未记录，去补记")
        backfill.performScrollTo().performClick()
        compose.onNodeWithText("计划日期 2026-12-05").assertIsDisplayed()
        tap("关闭")
        pressBack()
        backfill.performScrollTo().assertIsDisplayed()

        // 模拟前台收到通知点击，与 MainActivity 一样解析日期并交给导航层。
        val today = LocalDate.parse("2026-12-07")
        val tomorrow = today.plusDays(1)
        assertEquals(listOf(today, tomorrow), pillbox.reminderPlan(today, tomorrow)?.dates)
        val intent = ReminderIntents.openDateIntent(app, today)
        compose.runOnIdle { pendingDate.value = ReminderIntents.extractOpenDate(intent) }
        compose.onNodeWithText("第 13 粒 · 活性片").assertIsDisplayed()
        compose.onNodeWithText("计划日期 2026-12-07").assertIsDisplayed()
        assertNull(pendingDate.value)
        assertEquals(initialLogs, store.records.value.logs)

        tap("标记已服用")
        compose.onNodeWithText("实际服用 2026-12-07 21:00:00").performScrollTo().assertIsDisplayed()
        tap("关闭")
        pressBack()
        compose.onNodeWithText("已于 21:00 服用").performScrollTo().assertIsDisplayed()
        backfill.performScrollTo().assertIsDisplayed()
        val logs = store.records.value.logs
        assertEquals(Instant.parse("2026-12-07T13:00:00Z"), logs.single { it.date == today }.takenAt)
        assertEquals(initialLogs, logs.filterNot { it.date == today })
        assertEquals(listOf(tomorrow), pillbox.reminderPlan(today, tomorrow)?.dates)
    }

    @Test
    fun backfillsFromTheAccessibleDateButtonAndRefreshesToday() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13, setup = ::seedS4)
        val initialLogs = store.records.value.logs

        // 合并后的语义节点保留完整日期，作为读屏可聚焦的按钮。
        val dateButton = compose.onNodeWithText("2026 年 12 月 5 日未记录，去补记")
            .performScrollTo()
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        dateButton.performTouchInput { doubleClick() }
        compose.onNodeWithText("第 11 粒 · 活性片").assertIsDisplayed()
        compose.onNodeWithText("计划日期 2026-12-05").assertIsDisplayed()
        compose.onNodeWithText("未记录").assertIsDisplayed()
        compose.onNode(hasText(MedicationGuidance.TEXT) and hasAnyAncestor(isDialog()))
            .performScrollTo().assertIsDisplayed()
        assertEquals(initialLogs, store.records.value.logs)

        tap("补记服药")
        compose.onNodeWithText("归属计划 2026-12-05 · 第 11 粒").assertIsDisplayed()
        compose.onNodeWithText("实际服用时间").performTextReplacement("18:42")
        tap("保存记录")
        compose.onNodeWithText("实际服用 2026-12-05 18:42:00").assertIsDisplayed()
        val saved = store.records.value.logs.single { it.date == LocalDate.parse("2026-12-05") }
        assertEquals(Instant.parse("2026-12-05T10:42:00Z"), saved.takenAt)
        assertEquals(initialLogs.toSet() + saved, store.records.value.logs.toSet())

        tap("关闭")
        pressBack()
        compose.onNodeWithText("第 13 粒").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("未记录").performScrollTo().assertIsDisplayed()
        dateButton.assertDoesNotExist()
        compose.onNodeWithText("2026 年 12 月 4 日未记录，去补记").assertExists()
    }

    @Test
    fun cancellingBackfillAcrossMidnightLeavesTheOriginalDateUnrecorded() {
        val clock = MutableClock(Instant.parse("2026-12-07T15:59:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(clock, startingIndex = 13, setup = ::seedS4)
        val initialLogs = store.records.value.logs

        tap("2026 年 12 月 5 日未记录，去补记")
        tap("补记服药")
        compose.onNodeWithText("实际服用时间").performTextReplacement("18:42")
        compose.runOnIdle { clock.advanceToNextMidnight() }
        compose.onNodeWithText("归属计划 2026-12-05 · 第 11 粒").assertIsDisplayed()
        tap("取消")
        compose.onNodeWithText("计划日期 2026-12-05").assertIsDisplayed()
        compose.onNodeWithText("未记录").assertIsDisplayed()
        tap("关闭")
        pressBack()
        compose.onNodeWithText("今天").performScrollTo().assertIsDisplayed()
        assertEquals(initialLogs, store.records.value.logs)
    }

    @Test
    fun switchingBoardsWhileBackfillingMakesTheOldDateReadOnly() {
        val pillbox = launchAt("2026-12-22T02:00:00Z", startingIndex = 28)
        val board = store.records.value.boards.single()

        tap("2026 年 12 月 21 日未记录，去补记")
        tap("补记服药")
        compose.onNodeWithText("实际服用时间").performTextReplacement("18:42")
        compose.runOnIdle {
            assertTrue(pillbox.startNextBoard(board.id, board.endDate.plusDays(1)) is WriteResult.Ok)
        }
        compose.onNodeWithText("第 27 粒 · 安慰剂").assertIsDisplayed()
        compose.onNodeWithText("计划日期 2026-12-21").assertIsDisplayed()
        compose.onNodeWithText("未记录").assertIsDisplayed()
        compose.onNodeWithText("保存记录").assertDoesNotExist()
        compose.onNodeWithText("补记服药").assertDoesNotExist()
        tap("关闭")
        pressBack()
        compose.onNodeWithText("第 28 粒").assertIsDisplayed()
        compose.onNodeWithText("未记录，去补记", substring = true).assertDoesNotExist()
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun aBoardOnItsFirstDayHasNoBackfillButton() {
        launchAt("2026-11-25T02:00:00Z", startingIndex = 1)

        compose.onNodeWithText("第 1 粒").assertIsDisplayed()
        compose.onNodeWithText("未记录，去补记", substring = true).assertDoesNotExist()
    }

    @Test
    fun showsTheBoardThumbnailAndOpensTheMedbox() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithText("2026-11-25 至 2026-12-22 · 点按进入药盒")
            .performScrollTo().assertIsDisplayed().performClick()
        // 缩略图进入药盒页：药盒页显示当前药板与区间。
        compose.onNodeWithText("当前药板").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theThumbnailPaintsPlannedPillsSoTheyAreNotBlank() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        // 缩略图整体读屏描述：整块一次性朗读，不逐格重复。
        compose.onNodeWithContentDescription("计划中 15 粒", substring = true).assertExists()

        // 「计划中」的格子必须真的画出来：找出缩略图里强调色容器的像素。
        val thumbnail = compose.onNodeWithContentDescription("药板缩略图", substring = true)
            .performScrollTo()
        val bitmap = thumbnail.captureToImage().asAndroidBitmap()
        var plannedPixels = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (bitmap.getPixel(x, y) == 0xFFFBDDD9.toInt()) plannedPixels++
            }
        }
        // 15 个圆点各约 26dp；这里只要求明显大于 0，防止整排计划格不可见。
        assertTrue("计划中的格子应当可见，实际像素数：$plannedPixels", plannedPixels > 200)
    }

    @Test
    fun theQuickAddEntryOffersMedicationPeriodAndSymptom() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithContentDescription("快速记录").performClick()
        compose.onNodeWithText("补记服药").assertIsDisplayed()
        compose.onNodeWithText("记录经期").assertIsDisplayed()
        compose.onNodeWithText("记录症状").assertIsDisplayed()
        tap("补记服药")
        compose.onNodeWithContentDescription("第 11 粒，2026-12-05，活性片，未记录")
            .performScrollTo().performClick()
        compose.onNodeWithText("计划日期 2026-12-05").assertIsDisplayed()
    }

    @Test
    fun showsPeriodAndFocusSummaries() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        // 经期瓦片：昨天开始出血，今天是第 2 天。
        compose.onNodeWithText("第 2 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("自 2026-12-06").performScrollTo().assertIsDisplayed()
        // 专注瓦片：当日累计时长。
        compose.onNodeWithText("25 分钟").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("已完成 1 段会话").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun startsAFocusSessionFromTheTodayPage() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithText("开始专注").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("进行中").performScrollTo().assertIsDisplayed()
    }

    private fun launchAt(
        instant: String,
        startingIndex: Int? = null,
        setup: (PillboxService) -> Unit = {},
    ) = launch(FixedClock(Instant.parse(instant), ZoneId.of("Asia/Shanghai")), startingIndex, setup)

    private fun launch(clock: Clock, startingIndex: Int?, setup: (PillboxService) -> Unit): PillboxService {
        val pillbox = PillboxService(clock, store)
        startingIndex?.let { pillbox.createBoard(clock.today(), it) }
        setup(pillbox)
        // 经期用内存模块，喂入「昨天开始出血」，与今日页的期望摘要一致。
        val period = PeriodService(
            clock = clock,
            store = InMemoryPeriodStore(
                PeriodRecords(periods = listOf(SampleData.ongoingBleedingSince(clock.today()))),
            ),
        )
        // 专注同样喂入当日已完成的一段会话，供「今日累计」摘要断言。
        val focus = FocusService(
            clock,
            InMemoryFocusStore(listOf(SampleData.completedFocusSessionOn(clock.today(), clock))),
        )
        compose.setContent {
            PillboxTheme {
                PillboxApp(
                    app.storage, pillbox, period, focus, clock,
                    pendingDate = pendingDate.value,
                    onDateHandled = { pendingDate.value = null },
                )
            }
        }
        return pillbox
    }

    private fun seedS4(pillbox: PillboxService) {
        listOf("2026-11-30T21:05:00+08:00", "2026-12-01T22:40:00+08:00", "2026-12-06T08:15:00+08:00")
            .map(OffsetDateTime::parse)
            .forEach { actual ->
                assertTrue(pillbox.recordTaken(actual.toLocalDate(), actual) is WriteResult.Ok)
            }
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
    }
}
