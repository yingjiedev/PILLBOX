package com.pillbox.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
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
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.PrivateNote
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.reminder.ReminderCoordinator
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.testing.FakeReminderScheduler
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import com.pillbox.feature.today.TodayCard
import com.pillbox.feature.today.TodayCardSheet
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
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

    private lateinit var inputMode: InputModeManager
    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()
    private val pendingDate = mutableStateOf<LocalDate?>(null)

    @Test
    fun withoutBoardTheTodayPageOffersSetup() {
        launchAt("2026-12-07T02:00:00Z")
        compose.onNodeWithText("创建药板").assertExists()
        captureHealthScreenshot("today-empty")
        compose.onNodeWithText("创建药板").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("关闭建立药板").assertHeightIsAtLeast(48.dp).performClick()
        // 未建药板时不显示药板缩略图。
        compose.onNodeWithContentDescription("药板缩略图", substring = true)
            .assertDoesNotExist()
        compose.onNodeWithContentDescription("设置服药提醒").assertDoesNotExist()
        compose.onNodeWithContentDescription("快速记录").performClick()
        compose.onNodeWithText("补记服药").assertDoesNotExist()
        compose.onNodeWithText("建立药板").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("当天第 1 粒").assertIsDisplayed()
        captureHealthScreenshot("setup-today")
        assertTrue(store.records.value.boards.isEmpty())
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithContentDescription("选择开始记录日期")
            .performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        compose.onNodeWithText("保存药板").assertIsDisplayed().performClick()
        compose.onNodeWithText("第 1 粒 · 活性片").assertIsDisplayed()
        assertEquals(LocalDate.of(2026, 12, 7), store.records.value.boards.first().startDate)
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun firstPillShowsReminderStateAndKeepsBothQuickActionsAfterUndo() {
        val clock = FixedClock(Instant.parse("2026-12-31T13:04:00Z"), ZoneId.of("Asia/Shanghai"))
        val pills = PillboxService(clock, InMemoryPillboxStore())
        pills.createBoard(clock.today(), 1)
        val period = PeriodService(clock, InMemoryPeriodStore())
        val focus = FocusService(clock, InMemoryFocusStore())
        compose.setContent {
            PillboxTheme { PillboxApp(app.storage, pills, period, focus, clock) }
        }
        compose.onNodeWithText("未设置提醒").assertHasClickAction().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("第 1 粒 · 活性片").assertExists()
        compose.onNodeWithText("暂无出血记录").assertExists()
        captureHealthScreenshot("today-ready")
        compose.onNodeWithText("标记已服用").performScrollTo().performTouchInput { doubleClick() }
        compose.onNodeWithText("21:04").assertHasNoClickAction()
        captureHealthScreenshot("today-taken")
        tap("撤销记录")
        compose.onNodeWithText("今日未记录").assertExists()
        listOf("记录出血", "开始专注").forEach {
            compose.onNodeWithText(it).performScrollTo().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun configuredTodayKeepsTheSameThreeTasksAfterRecordingAndUndo() {
        val clock = FixedClock(Instant.parse("2026-12-07T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(clock, startingIndex = 14, setup = {}, modifier = Modifier.sizeIn(maxWidth = 360.dp, maxHeight = 640.dp))
        fun checkToday(status: String) {
            compose.onNodeWithContentDescription("选择日期，2026年12月7日，周一").assertIsDisplayed()
            compose.onNodeWithContentDescription("2026年12月7日，周一，今天")
                .assertIsSelected().assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 14 粒，$status"))
            compose.onNodeWithText("药盒").assertIsDisplayed()
            val next = if (status == "已服用") "明天" else "21:00"
            compose.onNodeWithText(next).assertIsDisplayed()
            compose.onNodeWithContentDescription("设置服药提醒")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "提醒已开启，$next"))
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).assertIsDisplayed()
            listOf("药盒", "经期", "专注", "开始专注").forEach { title ->
                compose.onNodeWithText(title).assertHasClickAction()
                    .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            }
        }
        checkToday("未记录")
        compose.onNodeWithText("标记已服用").assertHeightIsAtLeast(48.dp).performClick()
        checkToday("已服用")
        compose.onNodeWithText("已服用").assertHasNoClickAction()
        compose.onNodeWithText("10:00").assertHasNoClickAction()
        compose.onNodeWithText("撤销记录").assertHeightIsAtLeast(48.dp).performClick()
        checkToday("未记录")
        compose.onNodeWithText("标记已服用").assertIsDisplayed()
    }

    @Test
    fun lastDoseShowsOnlyUpcomingRemindersAcrossBoardChange() {
        val pillbox = launchAt("2026-12-31T02:00:00Z", startingIndex = 28)
        val board = store.records.value.boards.single()
        compose.onNodeWithText("21:00").assertIsDisplayed()
        tap("标记已服用")
        compose.onNodeWithText("暂无排期").assertHasClickAction().assertIsDisplayed()
        tap("撤销记录")
        compose.onNodeWithText("21:00").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(pillbox.startNextBoard(board.id, board.endDate.plusDays(1)) is WriteResult.Ok)
        }
        compose.onNodeWithText("21:00").assertIsDisplayed()
        tap("标记已服用")
        compose.onNodeWithText("明天").assertIsDisplayed()
        compose.onNodeWithText("21:00").assertDoesNotExist()
        tap("撤销记录")
        compose.onNodeWithText("21:00").assertIsDisplayed()
    }

    @Test
    fun sameDayResultFitsOneLineWithSlightlyEnlargedText() {
        val clock = FixedClock(Instant.parse("2026-12-29T14:05:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(clock, startingIndex = 1, setup = {}, modifier = Modifier.sizeIn(maxWidth = 375.dp), fontScale = 1.1f)
        tap("标记已服用")
        assertSingleLine("已服用")
        assertSingleLine("22:05")
    }

    private fun assertSingleLine(label: String) {
        val lines = mutableListOf<TextLayoutResult>()
        val text = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(lines) }
        val result = lines.single()
        assertEquals(1, result.lineCount)
        assertEquals(label.length, result.getLineEnd(0))
        assertTrue(!result.isLineEllipsized(0))
        assertTrue(
            "文本布局溢出 $label，段落 ${result.multiParagraph.width} × ${result.multiParagraph.height}，" +
                "容器 ${result.size}，字形 ${result.getLineLeft(0)}–${result.getLineRight(0)}",
            !result.hasVisualOverflow,
        )
        // 右对齐段落的测量宽度包含左侧留白。用实际占字宽度与可见区域比较。
        val bounds = text.fetchSemanticsNode().boundsInRoot
        assertTrue(result.getLineRight(0) - result.getLineLeft(0) <= bounds.width)
        assertTrue(result.getLineBottom(0) <= bounds.height)
    }

    @Test
    fun reminderAndCrossDayResultStayInSeparateRows() {
        checkCrossDayHome(Modifier.sizeIn(maxWidth = 360.dp, maxHeight = 640.dp))
    }

    @Test
    fun wideSystemGlyphsKeepCrossDayTimeOnOneLineAndActionsAligned() {
        checkCrossDayHome(Modifier) { content ->
            // 即使测试设备只有 360 dp 宽，也按实机视口排版。放宽字形模拟系统字体的字宽差异。
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(375.dp, 817.dp)) then
                    DeviceConfigurationOverride.FontScale(1.1f),
            ) {
                val typography = MaterialTheme.typography
                val wide = TextGeometricTransform(scaleX = 1.15f)
                MaterialTheme(
                    typography = typography.copy(
                        bodyMedium = typography.bodyMedium.copy(textGeometricTransform = wide),
                        bodySmall = typography.bodySmall.copy(textGeometricTransform = wide),
                    ),
                    content = content,
                )
            }
        }
        assertCardActions()
    }

    private fun checkCrossDayHome(
        modifier: Modifier,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ) {
        val clock = FixedClock(Instant.parse("2026-12-29T04:00:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(
            clock, startingIndex = 1,
            setup = { service ->
                service.updateReminder(enabled = false, time = LocalTime.of(21, 0))
                service.recordTaken(clock.today(), OffsetDateTime.parse("2026-12-28T23:50:00+08:00"))
            },
            modifier = modifier, fontScale = 1f, wrap = wrap,
        )
        val left = compose.onNodeWithText("药盒").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val status = compose.onNodeWithText("已服用")
            .assertIsDisplayed().assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
        val taken = compose.onNodeWithText("12月28日 23:50")
            .assertIsDisplayed().assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
        val undo = compose.onNodeWithText("撤销记录").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(undo.bottom <= status.top && undo.bottom <= taken.top)
        val reminder = compose.onNodeWithContentDescription("设置服药提醒")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "提醒已关闭，21:00"))
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp).assertHasClickAction().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(left.right <= reminder.left && reminder.bottom <= undo.top)
        assertTrue(left.center.y in reminder.top..reminder.bottom)
        compose.onNodeWithText("21:00", substring = true).assertDoesNotExist()
        assertSingleLine("12月28日 23:50")
    }

    @Test
    fun secondaryActionsShareABaselineBelowTheFullWidthPrimaryAction() {
        val clock = FixedClock(Instant.parse("2026-12-29T04:00:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(clock, startingIndex = 1, setup = {}, modifier = Modifier.sizeIn(maxWidth = 360.dp), fontScale = 1f)
        val primary = compose.onNodeWithText("标记已服用").getUnclippedBoundsInRoot()
        val secondary = compose.onNodeWithText("开始专注").getUnclippedBoundsInRoot()
        assertTrue(primary.right - primary.left > (secondary.right - secondary.left) * 2)
        tap("标记已服用")
        assertCardActions()
    }

    private fun assertCardActions() {
        fun action(label: String) = compose.onNodeWithText(label)
            .assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        val period = action("查看记录")
        val focus = action("开始专注")
        assertTrue(period.right < focus.left)
        assertEquals(period.top, focus.top)
        assertEquals(period.bottom, focus.bottom)
        assertTrue(action("撤销记录").bottom <= period.top)
    }

    @Test
    fun narrowLargeTextStacksTheCardsAndKeepsPillTypeVisible() {
        val clock = FixedClock(Instant.parse("2026-12-07T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(clock, startingIndex = 28, setup = {}, modifier = Modifier.sizeIn(maxWidth = 320.dp), fontScale = 2f)
        captureHealthScreenshot("today-large")
        compose.onNodeWithText("优思悦").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("第 28 粒 · 安慰剂").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("设置服药提醒").performScrollTo().assertIsDisplayed()
            .assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithText("标记已服用").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("第 28 粒 · 安慰剂").performScrollTo().assertIsDisplayed()
        assertTrue(
            compose.onNodeWithText("查看记录").getUnclippedBoundsInRoot().bottom <=
                compose.onNodeWithText("开始专注").getUnclippedBoundsInRoot().top,
        )
        listOf("撤销记录", "查看记录", "开始专注").forEach { action ->
            compose.onNodeWithText(action).performScrollTo().assertIsDisplayed().assertHasClickAction()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
        compose.onNodeWithText("出血第 2 天").assertIsDisplayed()
        compose.onNodeWithText("今日 25 分钟").assertIsDisplayed()
        captureHealthScreenshot("today-large-actions")
    }

    @Test
    fun earlierDoseDisplaysActualTimeIndependentlyOfReminder() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13, setup = ::seedS4)
        compose.onNodeWithText("第 13 粒 · 活性片").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("设置服药提醒").performScrollTo().assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "提醒已开启，21:00"))
        val tab = PillboxTab.MEDBOX
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
        compose.onNodeWithContentDescription("第 12 粒，2026-12-06，活性片，已服用", substring = true)
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("实际服用 2026-12-06 08:15:00").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun marksAndUndoesTodaysPillFromTheTodayPage() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13, setup = ::seedS4)
        val initialLogs = store.records.value.logs
        val today = LocalDate.parse("2026-12-07")

        compose.onNodeWithText("优思悦").assertIsDisplayed()
        compose.onNodeWithText("今日未记录").assertIsDisplayed()
        compose.onNodeWithText("第 13 粒 · 活性片").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("设置服药提醒").assertIsDisplayed()

        compose.onNodeWithText("标记已服用").performScrollTo().performTouchInput { doubleClick() }
        compose.onNodeWithText("已服用").assertHasNoClickAction()
        compose.onNodeWithText("10:00").assertHasNoClickAction()
        compose.onNodeWithText("标记已服用").assertDoesNotExist()
        assertEquals(1, store.records.value.logs.count { it.date == today })
        compose.onNodeWithText("出血第 2 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("今日 25 分钟").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("撤销记录").performScrollTo().performClick()
        compose.onNodeWithText("今日未记录").performScrollTo().assertIsDisplayed()
        assertEquals(initialLogs, store.records.value.logs)
        tap("标记已服用")
        assertEquals(1, store.records.value.logs.count { it.date == today })
    }

    @Test
    fun crossDayCorrectionKeepsTheOriginalLocalDateAndTimeOnToday() {
        val plan = LocalDate.of(2026, 12, 29)
        val pillbox = launchAt("2026-12-29T04:00:00Z", startingIndex = 1)
        tap("标记已服用")
        compose.runOnIdle {
            assertTrue(pillbox.recordTaken(plan, OffsetDateTime.parse("2026-12-28T23:50:00+01:00")) is WriteResult.Ok)
        }
        compose.onNodeWithText("12月28日 23:50").assertHasNoClickAction().assertIsDisplayed()
        compose.onNodeWithText("23:50").assertDoesNotExist()
        compose.onNodeWithText("撤销记录").assertHeightIsAtLeast(48.dp).performClick()
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun crossYearDoseIncludesTheActualYearAndLeavesThePlanOnJanuaryFirst() {
        val plan = LocalDate.of(2027, 1, 1)
        launchAt("2027-01-01T04:00:00Z", startingIndex = 1) { pillbox ->
            assertTrue(pillbox.recordTaken(plan, OffsetDateTime.parse("2026-12-31T23:55:00+08:00")) is WriteResult.Ok)
        }
        compose.onNodeWithText("2026年12月31日 23:55").performScrollTo().assertIsDisplayed()
        assertEquals(plan, store.records.value.logs.single().date)
    }

    @Test
    fun reminderAfterReturningFromBackfillMarksOnlyTodaysPill() {
        val pillbox = launchAt("2026-12-07T13:00:00Z", startingIndex = 13, setup = ::seedS4)
        val initialLogs = store.records.value.logs
        val backfill = compose.onNodeWithText("2026 年 12 月 5 日未记录，去补记")
        backfill.performScrollTo().performClick()
        compose.onNodeWithText("计划日期 2026-12-05").assertIsDisplayed()
        tap("关闭")
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.pressSystemBack()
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
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.pressSystemBack()
        compose.onNodeWithText("已服用").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("21:00").performScrollTo().assertIsDisplayed()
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
        // 12 月 6 日已记录，12 月 5 日仍用原来的历史补记入口。
        compose.onNodeWithContentDescription("忽略昨天的提示").assertDoesNotExist()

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
        // AlertDialog is hosted in a separate Android window; window detachment may follow
        // Compose's frame-idle signal. Still require the dialog to disappear within a bounded time.
        compose.waitUntil(5_000) {
            compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("第 13 粒 · 活性片")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("第 13 粒 · 活性片").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("今日未记录").performScrollTo().assertIsDisplayed()
        dateButton.assertDoesNotExist()
        compose.onNodeWithText("2026 年 12 月 4 日未记录，去补记").assertExists()
    }

    @Test
    fun cancellingBackfillAcrossMidnightLeavesTheOriginalDateUnrecorded() {
        val clock = MutableClock(Instant.parse("2026-12-07T15:59:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(clock, startingIndex = 13, setup = ::seedS4)
        val initialLogs = store.records.value.logs

        compose.onNodeWithText("2026 年 12 月 5 日未记录，去补记").performScrollTo().performClick()
        tap("补记服药")
        compose.onNodeWithText("实际服用时间").performTextReplacement("18:42")
        compose.runOnIdle { clock.advanceToNextMidnight() }
        compose.onNodeWithText("归属计划 2026-12-05 · 第 11 粒").assertIsDisplayed()
        tap("取消")
        compose.onNodeWithText("计划日期 2026-12-05").assertIsDisplayed()
        compose.onNodeWithText("未记录").assertIsDisplayed()
        tap("关闭")
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.pressSystemBack()
        compose.onNodeWithText("今日").performScrollTo().assertIsDisplayed()
        assertEquals(initialLogs, store.records.value.logs)
    }

    @Test
    fun switchingBoardsWhileBackfillingPreservesTheOriginalPlanAndDraft() {
        val pillbox = launchAt("2026-12-22T02:00:00Z", startingIndex = 28)
        val board = store.records.value.boards.single()

        compose.onNodeWithContentDescription("昨天未记录，2026-12-21，查看").performScrollTo().performClick()
        tap("补记服药")
        compose.onNodeWithText("实际服用时间").performTextReplacement("18:42")
        compose.runOnIdle {
            assertTrue(pillbox.startNextBoard(board.id, board.endDate.plusDays(1)) is WriteResult.Ok)
        }
        compose.onNodeWithText("归属计划 2026-12-21 · 第 27 粒").performScrollTo().assertIsDisplayed()
        tap("保存记录")
        compose.onNodeWithText("实际服用 2026-12-21 18:42:00").performScrollTo().assertIsDisplayed()
        tap("关闭")
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.pressSystemBack()
        compose.onNodeWithText("第 28 粒 · 安慰剂").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2026 年 12 月 20 日未记录，去补记").performScrollTo().assertIsDisplayed()
        assertEquals(board.id, store.records.value.logs.single().boardId)
    }

    private fun yesterdayAction(date: String) = compose.onNodeWithContentDescription("昨天未记录，$date，查看")

    private fun captureYesterday(name: String) {
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("captureYesterday") != "true") return
        val source = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        android.os.SystemClock.sleep(450)
        val bitmap = checkNotNull(source.uiAutomation.takeScreenshot())
        val dir = java.io.File(source.targetContext.filesDir, "yesterday-qa").apply { mkdirs() }
        java.io.File(dir, "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    private fun checkYesterdayActions(date: String) {
        val review = yesterdayAction(date).performScrollTo().assertIsDisplayed().assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        val ignore = compose.onNodeWithContentDescription("忽略昨天的提示")
            .performScrollTo().assertIsDisplayed().assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        val primary = compose.onNodeWithText("标记已服用").getUnclippedBoundsInRoot()
        val open = review.getUnclippedBoundsInRoot()
        val close = ignore.getUnclippedBoundsInRoot()
        assertTrue("昨日提示应位于今日打卡按钮下方", primary.bottom <= open.top)
        assertTrue("查看与忽略的触控区域不能重叠", open.right <= close.left || open.bottom <= close.top)
    }

    private fun closePillAndReturnHome() {
        tap("关闭")
        compose.waitUntil(5_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.pressSystemBack()
        compose.onNodeWithText("今日未记录").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun yesterdayPromptOpensPreviousBoardAndReturnsWithoutWriting() {
        val yesterday = LocalDate.of(2026, 12, 5)
        launchAt("2026-12-06T02:00:00Z") { service ->
            val old = (service.createBoard(yesterday, 28) as WriteResult.Ok).value
            assertTrue(service.startNextBoard(old.id, yesterday.plusDays(1)) is WriteResult.Ok)
        }
        val before = store.records.value
        compose.onNodeWithText("第 1 粒 · 活性片").performScrollTo().assertIsDisplayed()
        checkYesterdayActions(yesterday.toString())
        compose.onNodeWithText("2026 年 12 月 5 日未记录，去补记").assertDoesNotExist()
        yesterdayAction(yesterday.toString()).performTouchInput { click() }
        compose.onNodeWithText("2026年12月5日").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("第 28 粒 · 安慰剂").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("补记服药").assertHasClickAction()
        captureYesterday("yesterday-cross")
        closePillAndReturnHome()
        yesterdayAction(yesterday.toString()).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2026 年 12 月 4 日未记录，去补记").performScrollTo().assertIsDisplayed()
        assertEquals(before, store.records.value)
    }

    @Test
    fun ignoringYesterdayKeepsEarlierBackfillAndAllRecords() {
        val service = launchAt("2027-01-25T02:00:00Z", startingIndex = 25)
        val before = store.records.value
        val today = LocalDate.of(2027, 1, 25)
        val schedule = service.reminderPlan(today, today.plusDays(6))
        checkYesterdayActions("2027-01-24")
        captureYesterday("yesterday-entry")
        compose.onNodeWithContentDescription("忽略昨天的提示").performTouchInput { click() }
        yesterdayAction("2027-01-24").assertDoesNotExist()
        compose.onNodeWithContentDescription("忽略昨天的提示").assertDoesNotExist()
        compose.onNodeWithText("今日未记录").performScrollTo().assertIsDisplayed()
        captureYesterday("yesterday-ignored")
        compose.onNodeWithText("2027 年 1 月 24 日未记录，去补记").assertDoesNotExist()
        compose.onNodeWithText("2027 年 1 月 23 日未记录，去补记").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("计划日期 2027-01-23").performScrollTo().assertIsDisplayed()
        closePillAndReturnHome()
        yesterdayAction("2027-01-24").assertDoesNotExist()
        assertEquals(before, store.records.value)
        assertEquals(schedule, service.reminderPlan(today, today.plusDays(6)))
    }

    @Test
    fun narrowYesterdayPromptHidesAfterConfirmedNotTaken() {
        val clock = FixedClock(Instant.parse("2026-12-06T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val service = launch(
            clock, startingIndex = 12, setup = {},
            modifier = Modifier.sizeIn(maxWidth = 320.dp), fontScale = 2f,
        )
        val before = store.records.value
        val yesterday = clock.today().minusDays(1)
        checkYesterdayActions(yesterday.toString())
        captureYesterday("yesterday-narrow")
        yesterdayAction(yesterday.toString()).performScrollTo().performTouchInput { click() }
        compose.onNodeWithText("计划日期 2026-12-05").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("标记未服用").performScrollTo().assertIsDisplayed().performClick()
        val confirm = compose.onNodeWithText("确认未服用")
        if (!confirm.isDisplayed()) confirm.performScrollTo()
        confirm.assertIsDisplayed().performClick()
        compose.onNode(hasText("未服用") and hasAnyAncestor(isDialog())).assertExists()
        closePillAndReturnHome()
        yesterdayAction(yesterday.toString()).assertDoesNotExist()
        compose.onNodeWithContentDescription("忽略昨天的提示").assertDoesNotExist()
        assertEquals(before.logs, store.records.value.logs)
        val mark = store.records.value.notTaken.single()
        assertEquals(yesterday, mark.date)
        assertEquals(before.currentBoardId, mark.boardId)
        compose.onNodeWithText("2026 年 12 月 4 日未记录，去补记").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertTrue(service.undo(mark.boardId, mark.date) is WriteResult.Ok) }
        yesterdayAction(yesterday.toString()).performScrollTo().assertIsDisplayed()
        assertEquals(before, store.records.value)
    }

    @Test
    fun quickBackfillAcrossBoardsOpensTheOriginalPlanAndKeepsCurrentBoard() {
        val pillbox = launchAt("2027-01-01T02:00:00Z", startingIndex = 28) {
            val old = store.records.value.boards.single()
            it.startNextBoard(old.id, old.endDate.plusDays(1))
        }
        val current = store.records.value.currentBoardId
        compose.onNodeWithContentDescription("快速记录").performClick()
        tap("补记服药")
        compose.onNodeWithContentDescription("2026年12月31日，星期四").assertIsSelected()
        tap("查看药盒")
        compose.onNodeWithText("2026年12月31日").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("第 27 粒 · 安慰剂").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("关闭").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        captureHealthScreenshot("history-empty")
        tap("补记服药")
        compose.onNodeWithText("归属计划 2026-12-31 · 第 27 粒").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("实际服用时间").performScrollTo().performTextReplacement("26:30")
        tap("保存记录")
        compose.onNodeWithText("请输入有效的实际服用日期和时间。").assertIsDisplayed()
        assertTrue(store.records.value.logs.isEmpty())
        captureHealthScreenshot("history-error")
        compose.onNodeWithText("实际服用时间").performScrollTo().performTextReplacement("21:34")
        tap("保存记录")
        compose.onNodeWithText("实际服用 2026-12-31 21:34:00").performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("history-saved")
        assertEquals(current, store.records.value.currentBoardId)
        assertEquals(1, pillbox.monthReview(java.time.YearMonth.of(2026, 12)).recordedDays)
        tap("关闭")
        compose.pressSystemBack()
        compose.onNodeWithText("今日未记录").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aBoardOnItsFirstDayHasNoBackfillButton() {
        launchAt("2026-11-25T02:00:00Z", startingIndex = 1)

        compose.onNodeWithText("第 1 粒 · 活性片").assertIsDisplayed()
        compose.onNodeWithContentDescription("忽略昨天的提示").assertDoesNotExist()
        compose.onNodeWithText("未记录，去补记", substring = true).assertDoesNotExist()
    }

    @Test
    fun showsTheBoardThumbnailAndOpensTheMedbox() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithContentDescription("药板缩略图，2026-11-25 至 2026-12-22", substring = true)
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("本板记录").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("第 13 粒，2026-12-07，活性片，未记录", substring = true)
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun boardProgressCountsRecordsRatherThanElapsedDays() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        fun checkCounts(taken: Int, missing: Int) {
            compose.onNodeWithContentDescription(
                "已服用 $taken 粒，未记录 $missing 粒，计划中 15 粒",
                substring = true,
            ).performScrollTo().assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        }
        checkCounts(0, 13)
        tap("标记已服用")
        checkCounts(1, 12)
        tap("撤销记录")
        checkCounts(0, 13)
    }

    @Test
    fun weekAcrossNewYearOpensTheRequestedDateWithoutRecordingADose() {
        launchAt("2027-01-01T02:00:00Z", startingIndex = 13)
        compose.onNodeWithContentDescription("2027年1月1日，周五，今天").assertIsDisplayed().assertIsSelected()
        val yesterday = compose.onNodeWithContentDescription("2026年12月31日，周四")
            .performScrollTo().assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        yesterday.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        yesterday.performClick()
        assertSummaryDate("2026年", "12月31日")
        summaryText("medication", "第 12 粒 · 活性片")
        compose.onNodeWithText("计划日期 2026-12-31").assertDoesNotExist()
        captureDay("cross-year")
        summaryAction("pill").performClick()
        compose.onNodeWithText("计划日期 2026-12-31").assertIsDisplayed()
        compose.onNodeWithTag("day-summary").assertDoesNotExist()
        tap("关闭")
        compose.waitUntil(5_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.pressSystemBack()
        assertSummaryDate("2026年", "12月31日")
        closeDaySummary()
        compose.onNodeWithText("第 13 粒 · 活性片").performScrollTo().assertIsDisplayed()
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun datePickerCanBeCancelledAndOpensTheLocalCalendarDay() {
        launchAt("2026-12-06T16:01:00Z", startingIndex = 13)
        val title = compose.onNodeWithContentDescription("选择日期，2026年12月7日，周一")
        title.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
        compose.onNodeWithContentDescription("2026年12月6日，星期日")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        tap("取消")
        compose.onNodeWithTag("day-summary").assertDoesNotExist()
        compose.onNodeWithContentDescription("2026年12月7日，周一，今天").assertIsSelected()
        title.performClick()
        compose.onNodeWithContentDescription("2026年12月7日，星期一").assertIsSelected()
        tap("查看当天")
        assertSummaryDate("2026年", "12月7日")
        summaryText("medication", "第 13 粒 · 活性片")
        summaryAction("pill").performClick()
        compose.onNodeWithText("计划日期 2026-12-07").assertIsDisplayed()
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun daySummaryShowsOnlyTheSelectedDateAndHidesPrivateText() {
        val clock = FixedClock(Instant.parse("2027-01-25T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val date = clock.today()
        val privateText = "仅供测试的私密正文"
        val initial = PeriodRecords(
            periods = listOf(SampleData.ongoingBleedingSince(date)),
            amounts = mapOf(date to BleedingAmount.LIGHT),
            symptoms = listOf(SymptomDay(date, pain = PainLevel.MILD, mood = MoodLevel.CALM)),
            notes = mapOf(date to PrivateNote(privateText)),
        )
        val periodStore = InMemoryPeriodStore(initial)
        launch(clock, startingIndex = 25, setup = {}, periodStore = periodStore)
        val before = store.records.value
        captureDay("entry")
        compose.onNodeWithContentDescription("2027年1月25日，周一，今天").performScrollTo().performClick()
        assertSummaryDate("2027年", "1月25日")
        summaryText("medication", "药盒 · 未记录")
        summaryText("medication", "第 25 粒 · 安慰剂")
        summaryText("period", "出血第 2 天 · 少量")
        summaryText("symptoms", "轻度痛经 · 心情平稳")
        summaryText("note", "有私密备注")
        summaryText("focus", "25 分钟 · 1 段")
        compose.onNodeWithTag("day-summary-note").assertHasNoClickAction()
        compose.onNodeWithTag("day-summary-focus").assertHasNoClickAction()
        compose.onNodeWithText(privateText, substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription(privateText, substring = true, useUnmergedTree = true).assertDoesNotExist()
        captureDay("summary")
        closeDaySummary()

        compose.onNodeWithContentDescription("选择日期，2027年1月25日，周一").performClick()
        compose.onNodeWithContentDescription("2027年1月24日，星期日").performClick()
        tap("查看当天")
        assertSummaryDate("2027年", "1月24日")
        summaryText("medication", "第 24 粒 · 活性片")
        summaryText("period", "出血第 1 天")
        summaryText("symptoms", "未填写")
        summaryText("note", "无私密备注")
        summaryText("focus", "暂无已完成的专注")
        captureDay("previous")
        compose.pressSystemBack()
        compose.onNodeWithTag("day-summary").assertDoesNotExist()
        compose.onNodeWithContentDescription("2027年1月25日，周一，今天").assertIsSelected()
        assertEquals(before, store.records.value)
        assertEquals(initial, periodStore.records.value)
    }

    @Test
    fun daySummaryWithoutBoardShowsEmptyRowsWithoutCreatingRecords() {
        val clock = FixedClock(Instant.parse("2026-12-07T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val periodStore = InMemoryPeriodStore()
        val focusStore = InMemoryFocusStore()
        launch(clock, startingIndex = null, setup = {}, periodStore = periodStore, focusStore = focusStore)
        compose.onNodeWithContentDescription("2026年12月7日，周一，今天").performScrollTo().performClick()
        assertSummaryDate("2026年", "12月7日")
        summaryText("medication", "未建立药板")
        compose.onNodeWithTag("day-summary-pill").assertDoesNotExist()
        summaryText("period", "暂无出血记录")
        summaryText("symptoms", "未填写")
        summaryText("note", "无私密备注")
        summaryText("focus", "暂无已完成的专注")
        captureDay("empty")
        closeDaySummary()
        compose.onNodeWithText("创建药板").performScrollTo().assertIsDisplayed()
        assertTrue(store.records.value.boards.isEmpty())
        assertEquals(PeriodRecords(), periodStore.records.value)
        assertTrue(focusStore.sessions.value.isEmpty())
    }

    @Test
    fun daySummaryOutsideBoardHasNoPillAction() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 1)
        val before = store.records.value
        compose.onNodeWithContentDescription("选择日期，2026年12月7日，周一").performClick()
        compose.onNodeWithContentDescription("2026年12月6日，星期日").performClick()
        tap("查看当天")
        assertSummaryDate("2026年", "12月6日")
        summaryText("medication", "当天没有服药计划")
        compose.onNodeWithTag("day-summary-pill").assertDoesNotExist()
        summaryText("period", "出血第 1 天")
        captureDay("no-plan")
        summaryAction("period").performClick()
        compose.onNodeWithTag("day-summary").assertDoesNotExist()
        compose.onNodeWithContentDescription("编辑出血记录").performScrollTo().assertIsDisplayed()
        compose.pressSystemBack()
        assertSummaryDate("2026年", "12月6日")
        compose.onNodeWithTag("day-summary-pill").assertDoesNotExist()
        closeDaySummary()
        assertEquals(before, store.records.value)
    }

    @Test
    fun daySummaryFutureShowsPlannedDoseWithoutPeriodOrSymptomEditing() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        val before = store.records.value
        compose.onNodeWithContentDescription("2026年12月8日，周二").performScrollTo().performClick()
        assertSummaryDate("2026年", "12月8日")
        summaryText("medication", "药盒 · 计划中")
        summaryText("medication", "第 14 粒 · 活性片")
        compose.onNodeWithTag("day-summary-period").assertHasNoClickAction()
        compose.onNodeWithTag("day-summary-symptoms").assertHasNoClickAction()
        closeDaySummary()
        assertEquals(before, store.records.value)
    }

    @Test
    fun daySummaryEditsPastSymptomsAndCountsOnlyCompletedSessions() {
        val clock = FixedClock(Instant.parse("2026-12-08T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val date = clock.today().minusDays(1)
        val periodStore = InMemoryPeriodStore(
            PeriodRecords(commonSymptoms = mapOf(date to setOf(CommonSymptom.HEADACHE))),
        )
        val focusStore = InMemoryFocusStore(
            listOf(
                SampleData.baseFocusSession(),
                SampleData.cancelledFocusSession(),
                // 第二段以开始日归属，结束在次日，不并入今天。
                SampleData.baseFocusSession().copy(
                    id = "overnight", startedAt = SampleData.at(2026, 12, 7, 23, 55),
                    endedAt = SampleData.at(2026, 12, 8, 0, 10), activeSeconds = 15 * 60,
                ),
                SampleData.completedFocusSessionOn(clock.today(), clock).copy(id = "today"),
            ),
        )
        launch(clock, startingIndex = 14, setup = {}, periodStore = periodStore, focusStore = focusStore)
        val before = store.records.value
        compose.onNodeWithContentDescription("2026年12月7日，周一").performScrollTo().performClick()
        assertSummaryDate("2026年", "12月7日")
        summaryText("focus", "40 分钟 · 2 段")
        summaryText("symptoms", "头痛")
        summaryAction("symptoms").performClick()
        compose.onNodeWithTag("day-summary").assertDoesNotExist()
        compose.onNodeWithContentDescription("关闭状态快记").assertIsDisplayed()
        compose.onNodeWithText("轻度").performScrollTo().performClick()
        compose.pressSystemBack()
        assertSummaryDate("2026年", "12月7日")
        summaryText("symptoms", "轻度痛经")
        summaryText("symptoms", "头痛")
        summaryText("focus", "40 分钟 · 2 段")
        captureDay("edited")
        closeDaySummary()
        assertEquals(listOf(SymptomDay(date, pain = PainLevel.MILD)), periodStore.records.value.symptoms)
        assertEquals(before, store.records.value)
        compose.onNodeWithContentDescription("2026年12月8日，周二，今天").performScrollTo().performClick()
        assertSummaryDate("2026年", "12月8日")
        summaryText("symptoms", "未填写")
        summaryText("focus", "25 分钟 · 1 段")
        closeDaySummary()
    }

    @Test
    fun daySummaryNarrowLargeTextKeepsActionsReachable() {
        val clock = FixedClock(Instant.parse("2027-01-25T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val date = clock.today()
        val periodStore = InMemoryPeriodStore(
            PeriodRecords(
                periods = listOf(SampleData.ongoingBleedingSince(date)),
                amounts = mapOf(date to BleedingAmount.LIGHT),
                symptoms = listOf(SymptomDay(date, pain = PainLevel.MILD, mood = MoodLevel.CALM)),
                commonSymptoms = mapOf(date to setOf(CommonSymptom.HEADACHE, CommonSymptom.BACKACHE)),
                notes = mapOf(date to PrivateNote("仅供测试的私密正文")),
            ),
        )
        launch(clock, startingIndex = 25, setup = {}, periodStore = periodStore) { content ->
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                    DeviceConfigurationOverride.FontScale(2f),
            ) { content() }
        }
        compose.onNodeWithContentDescription("2027年1月25日，周一，今天").performScrollTo()
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertSummaryDate("2027年", "1月25日")
        summaryAction("pill")
        captureDay("narrow")
        summaryAction("period")
        summaryAction("symptoms")
        compose.onNodeWithTag("day-summary-focus").performScrollTo().assertIsDisplayed()
        summaryText("focus", "25 分钟 · 1 段")
        compose.onNodeWithTag("day-summary-close").assertIsDisplayed()
        captureDay("narrow-bottom")
        closeDaySummary()
        assertTrue(store.records.value.logs.isEmpty())
    }

    private fun summaryText(part: String, text: String) {
        compose.onNode(
            hasAnyAncestor(hasTestTag("day-summary-$part")) and hasText(text, substring = true),
            useUnmergedTree = true,
        ).assertExists()
    }

    private fun assertSummaryDate(year: String, day: String) {
        compose.onNodeWithTag("day-summary").assertIsDisplayed()
        summaryText("date", year)
        summaryText("date", day)
        compose.onNodeWithTag("day-summary-close").assertIsDisplayed().assertHasClickAction()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    private fun summaryAction(part: String) =
        compose.onNodeWithTag("day-summary-$part").performScrollTo()
            .assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    private fun closeDaySummary() {
        compose.onNodeWithTag("day-summary-close").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("day-summary")).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun captureDay(name: String) = captureTodayUi("captureDay", "day", name)

    private fun captureCards(name: String) = captureTodayUi("captureCards", "cards", name)

    private fun captureTodayUi(argument: String, group: String, name: String) {
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString(argument) != "true") return
        val source = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        source.waitForIdleSync()
        android.os.SystemClock.sleep(450)
        val bitmap = checkNotNull(source.uiAutomation.takeScreenshot())
        try {
            val dir = java.io.File(source.targetContext.filesDir, "$group-qa").apply { mkdirs() }
            java.io.File(dir, "$group-$name.png").outputStream().use {
                check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun todayCardsHiddenKeepActiveTimerAndReminderWarningReachable() = withCardPreferences("") {
        val clock = FixedClock(Instant.parse("2027-01-25T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val focusStore = InMemoryFocusStore()
        assertTrue(FocusService(clock, focusStore).start(1500) is WriteResult.Ok)
        launch(
            clock, startingIndex = 25, setup = {}, focusStore = focusStore,
            scheduler = FakeReminderScheduler(com.pillbox.core.model.reminder.PermissionState.DENIED),
        )
        compose.onNodeWithTag("today-home-reminder").performScrollTo().assertIsDisplayed()
            .assertHasClickAction().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("today-home-running").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("暂停").performScrollTo().assertIsDisplayed().assertHasClickAction()
    }

    @Test
    fun todayCardsPreferenceSurvivesReopenAndClearsToDefault() = withCardPreferences {
        val cards = listOf(TodayCard.FOCUS, TodayCard.PERIOD)
        val saved = com.pillbox.app.TodayCardPreferences(app)
        kotlinx.coroutines.runBlocking { assertTrue(saved.save(cards)) }
        val reopened = com.pillbox.app.TodayCardPreferences(app)
        assertEquals(cards, reopened.read())
        reopened.clear()
        assertEquals(TodayCard.entries, com.pillbox.app.TodayCardPreferences(app).read())
    }

    @Test
    fun todayCardsReorderAndHideKeepHistoryAndReminder() = withCardPreferences { preferences ->
        val clock = FixedClock(Instant.parse("2027-01-25T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val date = clock.today()
        val periodBefore = PeriodRecords(
            periods = listOf(SampleData.ongoingBleedingSince(date)),
            symptoms = listOf(SymptomDay(date, pain = PainLevel.MILD)),
            notes = mapOf(date to PrivateNote("合成备注")),
        )
        val period = InMemoryPeriodStore(periodBefore)
        val sessions = listOf(SampleData.completedFocusSessionOn(date, clock))
        val focus = InMemoryFocusStore(sessions)
        val pills = launch(
            clock, startingIndex = 25,
            setup = { service ->
                val actual = OffsetDateTime.parse("2027-01-25T09:00:00+08:00")
                assertTrue(service.recordTaken(date, actual) is WriteResult.Ok)
            },
            periodStore = period, focusStore = focus,
        )
        val before = store.records.value
        val plan = pills.reminderPlan(date, date.plusDays(6))
        openCardSettings(captureEntry = true)
        compose.onNodeWithTag("today-card-up-MEDBOX").assertIsNotEnabled()
        compose.onNodeWithTag("today-card-down-FOCUS").assertIsNotEnabled()
        captureCards("default")
        cardAction("up-FOCUS").performClick()
        cardAction("down-MEDBOX").performClick()
        cardAction("hide-PERIOD").performClick()
        assertCardPosition("FOCUS", "第 1 位，共 2 张")
        assertCardPosition("PERIOD", "已隐藏")
        assertTrue(!preferences.contains("visible"))
        captureCards("draft")
        saveCardsAndReturn()
        assertEquals("FOCUS,MEDBOX", preferences.getString("visible", null))
        compose.onNodeWithTag("today-home-PERIOD").assertDoesNotExist()
        val first = compose.onNodeWithTag("today-home-FOCUS").getUnclippedBoundsInRoot()
        val second = compose.onNodeWithTag("today-home-MEDBOX").getUnclippedBoundsInRoot()
        assertTrue("专注卡应在药盒卡之前", first.top < second.top || first.top == second.top && first.left < second.left)
        captureCards("result")
        assertEquals(before, store.records.value)
        assertEquals(plan, pills.reminderPlan(date, date.plusDays(6)))
        assertEquals(periodBefore, period.records.value)
        assertEquals(sessions, focus.sessions.value)
    }

    @Test
    fun todayCardsAllHiddenCanRestoreOneAndResetDefaults() = withCardPreferences { preferences ->
        launchAt("2027-01-25T02:00:00Z", startingIndex = 25)
        val before = store.records.value
        openCardSettings()
        TodayCard.entries.forEach { cardAction("hide-${it.name}").performClick() }
        compose.onNodeWithText("已全部隐藏").assertExists()
        saveCardsAndReturn()
        assertEquals("", preferences.getString("visible", null))
        TodayCard.entries.forEach { compose.onNodeWithTag("today-home-${it.name}").assertDoesNotExist() }
        compose.onNodeWithText("已隐藏全部卡片").performScrollTo().assertIsDisplayed()
        val restore = compose.onNodeWithTag("today-home-restore").performScrollTo().assertIsDisplayed()
            .assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        captureCards("hidden")
        restore.performClick()
        cardAction("settings").performClick()
        cardAction("show-PERIOD").performClick()
        saveCardsAndReturn()
        assertEquals("PERIOD", preferences.getString("visible", null))
        compose.onNodeWithTag("today-home-PERIOD").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("today-home-MEDBOX").assertDoesNotExist()
        compose.onNodeWithTag("today-home-FOCUS").assertDoesNotExist()
        openCardSettings()
        cardAction("reset").performClick()
        assertEquals("PERIOD", preferences.getString("visible", null))
        assertCardPosition("MEDBOX", "第 1 位，共 3 张")
        assertCardPosition("PERIOD", "第 2 位，共 3 张")
        assertCardPosition("FOCUS", "第 3 位，共 3 张")
        saveCardsAndReturn()
        assertEquals("MEDBOX,PERIOD,FOCUS", preferences.getString("visible", null))
        TodayCard.entries.forEach { compose.onNodeWithTag("today-home-${it.name}").assertExists() }
        compose.onNodeWithTag("today-home-restore").assertDoesNotExist()
        captureCards("restored")
        assertEquals(before, store.records.value)
    }

    @Test
    fun todayCardsNarrowLargeTextCancelsUnsavedDraft() = withCardPreferences("PERIOD,FOCUS") { preferences ->
        val clock = FixedClock(Instant.parse("2027-01-25T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(clock, startingIndex = 25, setup = {}) { content ->
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                    DeviceConfigurationOverride.FontScale(2f),
            ) { content() }
        }
        compose.onNodeWithTag("today-home-MEDBOX").assertDoesNotExist()
        openCardSettings()
        cardAction("up-FOCUS").performClick()
        cardAction("hide-PERIOD").performClick()
        cardAction("reset")
        captureCards("narrow")
        cardAction("show-MEDBOX").performClick()
        cardAction("done")
        captureCards("narrow-bottom")
        compose.pressSystemBack()
        compose.onNodeWithTag("today-card-sheet").assertDoesNotExist()
        assertEquals("PERIOD,FOCUS", preferences.getString("visible", null))
        cardAction("settings").performClick()
        assertCardPosition("PERIOD", "第 1 位，共 2 张")
        assertCardPosition("FOCUS", "第 2 位，共 2 张")
        assertCardPosition("MEDBOX", "已隐藏")
        compose.pressSystemBack()
        returnFromCardSettings()
        compose.onNodeWithTag("today-home-MEDBOX").assertDoesNotExist()
        compose.onNodeWithTag("today-home-PERIOD").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("today-home-FOCUS").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun todayCardsFailedSaveRetainsDraftAndRetries() {
        val presented = mutableStateOf(true)
        val firstAttempt = CompletableDeferred<Boolean>()
        val attempts = mutableListOf<List<TodayCard>>()
        compose.setContent {
            PillboxTheme {
                if (presented.value) TodayCardSheet(
                    initial = TodayCard.entries,
                    onSave = { cards ->
                        attempts.add(cards)
                        if (attempts.size == 1) firstAttempt.await() else true
                    },
                    onDismiss = { presented.value = false },
                )
            }
        }
        cardAction("hide-MEDBOX").performClick()
        cardAction("up-FOCUS").performClick()
        cardAction("done").performClick()
        try {
            compose.onNodeWithTag("today-card-done").assertIsNotEnabled().assert(hasText("正在保存"))
            compose.onNodeWithTag("today-card-reset").assertIsNotEnabled()
            compose.onNodeWithTag("today-card-show-MEDBOX").assertIsNotEnabled()
        } finally {
            firstAttempt.complete(false)
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("today-card-error")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("today-card-error").performScrollTo().assertIsDisplayed()
        assertCardPosition("FOCUS", "第 1 位，共 2 张")
        assertCardPosition("MEDBOX", "已隐藏")
        val retry = cardAction("done").assert(hasText("重试保存"))
        captureCards("error")
        retry.performClick()
        awaitCardSheetDismissed()
        val expected = listOf(TodayCard.FOCUS, TodayCard.PERIOD)
        assertEquals(listOf(expected, expected), attempts)
    }

    /** 只替换目标键。即使用例中途失败，也还原原来的卡片顺序或未设置状态。 */
    private fun withCardPreferences(
        initial: String? = null,
        block: (android.content.SharedPreferences) -> Unit,
    ) {
        val preferences = app.getSharedPreferences("today_cards", android.content.Context.MODE_PRIVATE)
        val previous = preferences.getString("visible", null)
        try {
            check(preferences.edit().putString("visible", initial).commit())
            block(preferences)
        } finally {
            check(preferences.edit().putString("visible", previous).commit())
        }
    }

    private fun openCardSettings(captureEntry: Boolean = false) {
        compose.onNodeWithContentDescription("设置").performScrollTo().assertIsDisplayed().performClick()
        val entry = cardAction("settings")
        if (captureEntry) captureCards("entry")
        entry.performClick()
        compose.onNodeWithTag("today-card-sheet").assertIsDisplayed()
    }

    private fun cardAction(part: String) =
        compose.onNodeWithTag("today-card-$part").performScrollTo().assertIsDisplayed()
            .assertHasClickAction().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun assertCardPosition(card: String, expected: String) {
        compose.onNode(
            hasAnyAncestor(hasTestTag("today-card-row-$card")) and
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected),
        ).assertExists()
    }

    private fun awaitCardSheetDismissed() {
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("today-card-sheet")).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun saveCardsAndReturn() {
        cardAction("done").performClick()
        awaitCardSheetDismissed()
        returnFromCardSettings()
    }

    private fun returnFromCardSettings() {
        compose.onNodeWithContentDescription("返回").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("快速记录").assertExists()
    }

    @Test
    fun theQuickAddEntryOffersMedicationPeriodAndSymptom() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithContentDescription("快速记录").performClick()
        listOf("补记服药", "记录经期", "记录症状").forEach {
            compose.onNodeWithText(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
        captureHealthScreenshot("today-quick")
        tap("补记服药")
        compose.onNodeWithContentDescription("2026年12月6日，星期日")
            .assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 12 粒，未记录"))
        compose.onNodeWithContentDescription("2026年12月7日，星期一").assertDoesNotExist()
        compose.onNodeWithContentDescription("2026年12月5日，星期六").performClick()
        compose.onNodeWithText("12 月 5 日 · 第 11 粒，未记录").assertIsDisplayed()
        tap("查看药盒")
        compose.onNodeWithTag("day-summary").assertDoesNotExist()
        compose.onNodeWithText("计划日期 2026-12-05").assertIsDisplayed()
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun quickBackfillRespectsTheYearBoundaryAndCancelsWithoutWriting() {
        launchAt("2026-12-31T16:01:00Z", startingIndex = 13)
        compose.onNodeWithContentDescription("快速记录").performClick()
        tap("补记服药")
        compose.onNodeWithContentDescription("2026年12月31日，星期四").assertIsSelected()
        tap("取消")
        compose.onNode(isDialog()).assertDoesNotExist()
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun quickPeriodActionsRevealTheRequestedSectionAndReturnHome() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        compose.onNodeWithContentDescription("快速记录").performClick()
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithText("记录症状").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("选择快记年月，2026 年 12 月").assertIsDisplayed().assertIsFocused()
        compose.onNodeWithContentDescription("关闭状态快记").assertIsDisplayed()
        compose.pressSystemBack()
        compose.onNodeWithContentDescription("关闭状态快记").assertDoesNotExist()
        compose.onNodeWithContentDescription("快速记录").performClick()
        tap("记录经期")
        compose.onNodeWithText("选择结束日").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("编辑出血记录").assertIsDisplayed()
        compose.pressSystemBack()
        compose.onNodeWithText("出血第 2 天").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun quickSymptomEducationReturnsThroughOriginalPanelToToday() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        compose.onNodeWithContentDescription("快速记录").performClick()
        tap("记录症状")
        compose.onNodeWithText("轻度").performScrollTo().performClick()
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        val knowledge = compose.onNodeWithContentDescription("痛经舒缓知识")
        knowledge.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        knowledge.performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("健康建议，仅供参考").assertIsDisplayed()
        compose.pressSystemBack()
        knowledge.assertIsFocused()
        compose.onNodeWithContentDescription("关闭状态快记").assertIsDisplayed()
        compose.pressSystemBack()
        compose.onNodeWithContentDescription("快速记录").assertIsDisplayed()
        compose.onNodeWithContentDescription("痛经舒缓知识").assertDoesNotExist()
    }

    @Test
    fun staleHomeCannotMarkYesterdayAfterMidnight() {
        val clock = MutableClock(Instant.parse("2026-12-07T15:59:00Z"), ZoneId.of("Asia/Shanghai"))
        launch(clock, startingIndex = 13, setup = {})
        compose.runOnIdle { clock.advanceToNextMidnight() }
        tap("标记已服用")
        compose.onNodeWithText("日期已变化，请核对今天的药板后再记录。").performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("today-error")
        assertTrue(store.records.value.logs.isEmpty())
    }

    @Test
    fun showsPeriodAndFocusSummaries() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        // 经期任务：昨天开始出血，今天是第 2 天。
        compose.onNodeWithText("出血第 2 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("12月6日开始").performScrollTo().assertIsDisplayed()
        // 专注任务：当日累计时长。
        compose.onNodeWithText("今日 25 分钟").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("已完成 1 段会话").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun tabSwitchNeverShowsTwoPagesWhileTheIndicatorMoves() {
        launchAt("2026-12-07T02:00:00Z")
        val quickRecord = compose.onNodeWithContentDescription("快速记录").assertIsDisplayed()
        val emptyBoard = compose.onNodeWithText("还没有设置药板")
        val medbox = PillboxTab.MEDBOX
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("${medbox.title}，${medbox.description}").performClick()
        repeat(5) {
            compose.mainClock.advanceTimeByFrame()
            assertTrue("切页第 ${it + 1} 帧应只展示一页", quickRecord.isDisplayed() xor emptyBoard.isDisplayed())
        }
        emptyBoard.assertIsDisplayed()
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun dragToPeriodLeavesTheCalendarActionAboveTheBarAndBackReturnsHome() {
        launchAt("2026-12-07T02:00:00Z")
        fun tab(tab: PillboxTab) = compose.onNodeWithContentDescription("${tab.title}，${tab.description}")
        tab(PillboxTab.TODAY).performTouchInput {
            down(center)
            moveTo(center + Offset(width * 2f, 0f))
            up()
        }
        val period = tab(PillboxTab.PERIOD).assertIsSelected()
        val calendar = compose.onNodeWithContentDescription("切换至周历").performScrollTo().assertIsDisplayed()
        assertTrue(calendar.getUnclippedBoundsInRoot().bottom < period.getUnclippedBoundsInRoot().top)
        calendar.performTouchInput { click() }
        compose.onNodeWithContentDescription("切换至月历").assertExists()
        compose.pressSystemBack()
        tab(PillboxTab.TODAY).assertIsSelected()
        compose.onNodeWithText("创建药板").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun startsAFocusSessionFromTheTodayPage() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithText("本次 25 分钟").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("开始专注").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("进行中").performScrollTo().assertIsDisplayed()
    }

    private fun launchAt(
        instant: String,
        startingIndex: Int? = null,
        setup: (PillboxService) -> Unit = {},
    ) = launch(FixedClock(Instant.parse(instant), ZoneId.of("Asia/Shanghai")), startingIndex, setup)

    private fun launch(
        clock: Clock,
        startingIndex: Int?,
        setup: (PillboxService) -> Unit,
        modifier: Modifier = Modifier,
        fontScale: Float? = null,
        periodStore: InMemoryPeriodStore = InMemoryPeriodStore(
            PeriodRecords(periods = listOf(SampleData.ongoingBleedingSince(clock.today()))),
        ),
        focusStore: InMemoryFocusStore = InMemoryFocusStore(
            listOf(SampleData.completedFocusSessionOn(clock.today(), clock)),
        ),
        scheduler: FakeReminderScheduler = FakeReminderScheduler(),
        wrap: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ): PillboxService {
        var control: ReminderCoordinator? = null
        val pillbox = PillboxService(clock, store) { control?.refresh() }
        startingIndex?.let { pillbox.createBoard(clock.today(), it) }
        setup(pillbox)
        val reminder = ReminderCoordinator(clock, scheduler, pillbox)
        control = reminder
        reminder.refresh()
        val period = PeriodService(clock, periodStore)
        val focus = FocusService(clock, focusStore)
        compose.setContent {
            inputMode = LocalInputModeManager.current
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides (fontScale?.let { Density(density.density, it) } ?: density)) {
                Box(modifier) {
                    PillboxTheme {
                        wrap {
                            PillboxApp(
                                app.storage, pillbox, period, focus, clock,
                                reminder = reminder,
                                pendingDate = pendingDate.value,
                                onDateHandled = { pendingDate.value = null },
                            )
                        }
                    }
                }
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
