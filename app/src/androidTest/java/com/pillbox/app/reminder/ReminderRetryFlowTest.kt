package com.pillbox.app.reminder

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.app.navigation.PillboxTab
import com.pillbox.app.navigation.captureHealthScreenshot
import com.pillbox.core.designsystem.component.ReminderBell
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderChannel
import com.pillbox.core.model.reminder.ReminderCoordinator
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderRetryFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val store = InMemoryPillboxStore()
    private val scheduler = FailingScheduler()
    private lateinit var inputMode: InputModeManager

    private fun launchApp(withReminder: Boolean = true, withBoard: Boolean = true) {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val clock = FixedClock(SampleData.at(2026, 12, 7, 10, 0), ZoneId.of("Asia/Shanghai"))
        var control: ReminderCoordinator? = null
        val pillbox = PillboxService(clock, store) { control?.refresh() }
        if (withBoard) pillbox.createBoard(clock.today(), 13)
        if (withReminder) pillbox.updateReminder(true, LocalTime.of(20, 45))
        val reminder = ReminderCoordinator(clock, scheduler, pillbox)
        control = reminder
        reminder.refresh()
        val period = PeriodService(clock, InMemoryPeriodStore(), medication = pillbox)
        val focus = FocusService(clock, InMemoryFocusStore())
        compose.setContent {
            inputMode = LocalInputModeManager.current
            PillboxTheme {
                PillboxApp(
                    app.storage, pillbox, period, focus, clock, reminder = reminder,
                    alertSettings = { ReminderBell("结束提醒", "已关闭", active = false, onClick = {}) },
                )
            }
        }
    }

    private fun openTab(tab: PillboxTab) {
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
    }

    @Test
    fun tabTitlesKeepTheSameTypographyAndBaselineWithHeaderActions() {
        launchApp(withReminder = false)
        val titles = PillboxTab.entries.map { tab ->
            if (tab != PillboxTab.TODAY) openTab(tab)
            val title = compose.onNode(
                hasText(tab.title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
                useUnmergedTree = true,
            ).assertIsDisplayed()
            val results = mutableListOf<TextLayoutResult>()
            title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            assertEquals(1, layout.lineCount)
            val bounds = title.fetchSemanticsNode().boundsInRoot
            captureHealthScreenshot("header-${tab.name.lowercase()}")
            assertFalse("${tab.title} 标题溢出，段落 ${layout.multiParagraph.width}，容器 ${layout.size}", layout.hasVisualOverflow)
            Triple(tab, layout.layoutInput.style, bounds.top + layout.firstBaseline)
        }
        val (_, style, baseline) = titles.first()
        assertEquals(28.sp, style.fontSize)
        titles.drop(1).forEach { (tab, other, y) ->
            assertEquals(style.fontSize, other.fontSize)
            assertEquals(style.lineHeight, other.lineHeight)
            assertEquals(style.fontWeight, other.fontWeight)
            assertEquals(tab.title, baseline, y, 1f)
        }
    }

    @Test
    fun tabActionsUseReadableLabelsAndFullTouchTargets() {
        launchApp(withReminder = false)
        fun action(label: String, size: Int = 16, centered: Boolean = true) = compose.onNodeWithText(label)
            .performScrollTo().assertIsDisplayed().assertHasClickAction()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .also { button ->
                val results = mutableListOf<TextLayoutResult>()
                val text = compose.onNodeWithText(label, useUnmergedTree = true)
                text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read -> read(results) }
                assertEquals(label, size.sp, results.single().layoutInput.style.fontSize)
                if (centered) {
                    val target = button.fetchSemanticsNode().boundsInRoot.center
                    val actual = text.fetchSemanticsNode().boundsInRoot.center
                    assertEquals("$label 水平居中", target.x, actual.x, 1f)
                    assertEquals("$label 垂直居中", target.y, actual.y, 1f)
                }
            }

        action("标记已服用")
        action("记录出血", centered = false)
        openTab(PillboxTab.MEDBOX)
        action("标记已服用", size = 15).performClick()
        action("更正记录", size = 15)
        captureHealthScreenshot("header-recorded")
        openTab(PillboxTab.PERIOD)
        action("记录开始日", centered = false)
        action("记症状", centered = false)
        captureHealthScreenshot("header-symptoms")
        openTab(PillboxTab.FOCUS)
        action("开始专注").performClick()
        action("暂停").performClick()
        action("继续")
        action("结束并计入")
        captureHealthScreenshot("header-paused")
    }

    private fun returnFromSettings(change: () -> Unit) {
        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.onActivity { change() }
        scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun assertWarning(text: String) {
        compose.onNodeWithText("设定时间  20:45").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("20:45 · 提醒已开启").assertDoesNotExist()
    }

    private fun reminderIcon(state: String) =
        compose.onNodeWithContentDescription("设置服药提醒")
            .performScrollTo().assertIsDisplayed().assertHasClickAction()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))

    @Test
    fun medboxTitleBellEditsSameReminderAndReturnsToBoard() {
        scheduler.failing = false
        launchApp()
        openTab(PillboxTab.MEDBOX)
        reminderIcon("提醒已开启，20:45").performClick()
        compose.onNodeWithText("服药提醒").assertIsDisplayed()
        compose.onNodeWithText("响铃和振动").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("每日提醒") and isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("完成").performClick()
        compose.onNodeWithContentDescription("服药日历").assertIsDisplayed()
        reminderIcon("提醒已关闭，20:45").performClick()
        compose.onNodeWithText("修改").performScrollTo().performClick()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("完成").performClick()
        assertEquals(false, store.records.value.reminderSettings.enabled)
        assertEquals(LocalTime.of(20, 45), store.records.value.reminderSettings.time)
        compose.onNodeWithText("20:45 · 提醒已关闭").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun medboxTitleBellExplainsMissingBoardBeforeSetup() {
        launchApp(withReminder = false, withBoard = false)
        val before = store.records.value
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("还没有设置药板").assertIsDisplayed()
        captureHealthScreenshot("header-empty")
        reminderIcon("请先建立药板").performClick()
        compose.onNodeWithText("去建立药板").assertIsDisplayed().performClick()
        compose.onNodeWithText("保存药板").assertIsDisplayed()
        captureHealthScreenshot("setup-reminder")
        compose.onNodeWithContentDescription("增加一粒").performClick()
        compose.onNodeWithContentDescription("关闭建立药板").performClick()
        compose.onNodeWithText("去建立药板").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("当天第 1 粒").assertIsDisplayed()
        assertEquals(before, store.records.value)
        compose.onNodeWithText("保存药板").performClick()
        compose.onNode(hasText("每日提醒") and isToggleable()).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("完成").performClick()
        assertEquals(2, store.records.value.boards.size)
        assertEquals(before.reminderSettings, store.records.value.reminderSettings)
    }

    @Test
    fun unsetReminderIconOpensSettingsWithoutEnablingOrCreatingAReminder() {
        launchApp(withReminder = false)
        val initial = store.records.value
        compose.onNodeWithText("设置每日提醒").assertDoesNotExist()
        reminderIcon("未设置提醒").performClick()
        compose.onNode(hasText("每日提醒") and isToggleable()).assertIsDisplayed()
        compose.onNodeWithText("设置时间").performScrollTo().assertIsDisplayed()
        assertEquals(initial, store.records.value)
    }

    @Test
    fun timeDraftCanBeCancelledOrSavedWhileTheSwitchStaysOff() {
        launchApp(withReminder = false)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("未设置提醒").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNode(hasText("每日提醒") and isToggleable()).assertIsDisplayed()
        val settings = store.records.value.reminderSettings
        compose.onNodeWithText("设置时间").performScrollTo().performClick()
        compose.onNodeWithContentDescription("20时")
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("20时").assertIsSelected()
        compose.onNodeWithText("取消").performClick()
        assertEquals(settings, store.records.value.reminderSettings)

        compose.onNodeWithText("设置时间").performClick()
        compose.onNodeWithText("键盘输入").performClick()
        val hour = compose.onNodeWithContentDescription("小时")
        val minute = compose.onNodeWithContentDescription("分钟")
        hour.assertTextContains("21").assertIsFocused().performTextInput("23")
        hour.assertTextContains("23").performImeAction()
        minute.assertIsFocused().performTextReplacement("60")
        compose.onNodeWithText("分钟请输入 00 至 59").assertExists()
        compose.onNodeWithText("保存时间").assertIsNotEnabled()
        assertEquals(settings, store.records.value.reminderSettings)
        minute.performTextReplacement("59")
        compose.onNodeWithText("保存时间").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(settings.copy(time = LocalTime.of(23, 59)), store.records.value.reminderSettings)
        compose.onNodeWithText("23:59 · 提醒已关闭").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("设置每日提醒").assertDoesNotExist()
        compose.onNodeWithText("23:59", substring = true).assertDoesNotExist()
        reminderIcon("提醒已关闭，23:59").performClick()
        compose.onNode(hasText("每日提醒") and isToggleable()).assertIsDisplayed()
        compose.onNodeWithText("已关闭，保留上次设置的时间").assertIsDisplayed()
    }

    @Test
    fun swipingMinutesSnapsToTheValueThatWillBeSaved() {
        scheduler.failing = false
        launchApp()
        openTab(PillboxTab.MEDBOX)
        compose.onNode(hasText("20:45") and hasText("提醒时间")).performScrollTo().performClick()
        compose.onNodeWithContentDescription("45分").assertIsSelected().performTouchInput {
            swipe(center, center.copy(y = center.y - height), durationMillis = 650)
        }
        compose.onNodeWithContentDescription("46分").assertIsSelected()
        compose.onNodeWithText("保存时间").performClick()
        assertEquals(LocalTime.of(20, 46), store.records.value.reminderSettings.time)
    }

    @Test
    fun firstEnableConfirmsBothTheTimeAndTheSwitch() {
        scheduler.failing = false
        launchApp(withReminder = false)
        openTab(PillboxTab.MEDBOX)
        compose.onNode(hasText("每日提醒") and isToggleable()).performScrollTo().performClick()
        compose.onNodeWithContentDescription("59分").performClick()
        compose.onNodeWithContentDescription("59分").assertIsSelected()
        compose.onNodeWithText("键盘输入").performClick()
        compose.onNodeWithContentDescription("分钟").assertTextContains("59")
        compose.onNodeWithContentDescription("小时").performTextReplacement("00")
        compose.onNodeWithText("滚轮选择").performClick()
        compose.onNodeWithContentDescription("0时").assertIsSelected()
        compose.onNodeWithContentDescription("0分").performClick()
        compose.onNodeWithText("保存并开启").performClick()
        val saved = store.records.value.reminderSettings
        assertEquals(true, saved.enabled)
        assertEquals(LocalTime.MIDNIGHT, saved.time)
        compose.onNodeWithText("试发提醒").assertIsDisplayed()
    }

    @Test
    fun trialAndChannelChangesLeaveTimeAndRecordsAlone() {
        scheduler.failing = false
        launchApp()
        val initial = store.records.value
        reminderIcon("提醒已开启，20:45").performClick()
        compose.onNodeWithText("响铃和振动").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, scheduler.opened)
        returnFromSettings { scheduler.channel = ReminderChannel(sound = false, vibration = true) }
        compose.onNodeWithText("仅振动").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("试发提醒").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("试发提醒").assertIsNotEnabled()
        compose.onNodeWithText("已试发，请查收").performScrollTo().assertIsDisplayed()
        assertEquals(1, scheduler.tests)
        assertEquals(initial, store.records.value)
        returnFromSettings { scheduler.channel = ReminderChannel(sound = false, vibration = false) }
        compose.onNodeWithText("静默通知").performScrollTo().assertIsDisplayed()
        returnFromSettings { scheduler.channel = ReminderChannel(sound = true, vibration = false) }
        compose.onNodeWithText("仅响铃").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("每日提醒") and isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("试发提醒").assertDoesNotExist()
    }

    @Test
    fun deniedPermissionAndClosedChannelRemainActionableAndRecoverOnResume() {
        scheduler.failing = false
        scheduler.permission = PermissionState.DENIED
        launchApp()
        assertWarning("通知未开启，查看设置")
        compose.onNodeWithText("通知未开启，查看设置").performClick()
        // 不手动滚动，验证从首页直达设置入口。
        compose.onNode(hasText("每日提醒") and isToggleable()).assertIsDisplayed()
        compose.onNodeWithText("试发提醒").assertDoesNotExist()
        compose.onNodeWithText("去系统设置").performScrollTo().assertIsDisplayed()
        assertWarning("通知未开启，查看设置")

        returnFromSettings {
            scheduler.permission = PermissionState.GRANTED
            scheduler.channelEnabled = false
        }
        assertWarning("提醒渠道已关闭，查看设置")
        compose.onNodeWithText("试发提醒").assertDoesNotExist()
        compose.onNodeWithText("打开每日提醒渠道设置").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.TODAY)
        assertWarning("提醒渠道已关闭，查看设置")
        compose.onNodeWithText("标记已服用").performScrollTo().performClick()
        compose.onNodeWithText("撤销记录").performScrollTo().assertIsDisplayed()

        returnFromSettings { scheduler.channelEnabled = true }
        compose.onNodeWithText("提醒渠道已关闭，查看设置").assertDoesNotExist()
        reminderIcon("提醒已开启，明天")
        compose.onNodeWithText("明天").assertIsDisplayed().assertHasClickAction()
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("20:45 · 提醒已开启").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun exactPermissionGrantWithoutBroadcastReplacesFallbackOnResume() {
        scheduler.failing = false
        scheduler.exactPermission = false
        launchApp()
        val initial = store.records.value
        assertWarning("提醒可能延迟，查看设置")
        compose.runOnIdle { assertFalse(scheduler.exactAlarmAllowed()) }
        val before = scheduler.scheduleCount

        // 仅改变系统授权，模拟授权广播未到达；上一轮仍是非精确排期。
        returnFromSettings {
            scheduler.exactPermission = true
            assertFalse(scheduler.exactAlarmAllowed())
        }
        compose.onNodeWithText("提醒可能延迟，查看设置").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(before + 1, scheduler.scheduleCount)
            assertEquals(true, scheduler.exactAlarmAllowed())
            assertEquals(initial, store.records.value)
        }
        returnFromSettings { }
        compose.runOnIdle { assertEquals(before + 1, scheduler.scheduleCount) }

        returnFromSettings { scheduler.exactPermission = false }
        assertWarning("提醒可能延迟，查看设置")
        compose.runOnIdle {
            assertEquals(before + 2, scheduler.scheduleCount)
            assertEquals(initial, store.records.value)
        }
    }

    @Test
    fun savedTimeRemainsVisibleAndRetryOnlySchedulesTheSavedPlan() {
        launchApp()
        val saved = store.records.value
        assertWarning("提醒未安排，查看设置")
        openTab(PillboxTab.MEDBOX)
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithText("时间已保存，提醒未安排")
            .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText("每日提醒") and isToggleable()).assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("服药提醒").assertIsDisplayed()
        compose.onNode(hasText("20:45") and hasText("提醒时间"))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("系统安排提醒未完成。").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("提醒时间保存失败，请重试。").assertDoesNotExist()
        compose.runOnIdle { scheduler.failing = false }
        compose.onNodeWithText("重试提醒").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("重试提醒").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(saved, store.records.value)
            assertEquals(LocalTime.of(20, 45), scheduler.latest?.time)
        }
    }

    private class FailingScheduler : ReminderScheduler {
        var permission = PermissionState.GRANTED
        var channelEnabled = true
        var failing = true
        var latest: ReminderPlan? = null
        var exactPermission = true
        private var scheduledExact = true
        var scheduleCount = 0
            private set

        override fun exactAlarmPermissionGranted() = exactPermission
        override fun exactAlarmAllowed() = scheduledExact && exactPermission

        override fun schedule(plan: ReminderPlan): ReminderPlan {
            check(!failing) { "synthetic scheduling failure" }
            latest = plan
            scheduledExact = exactPermission
            scheduleCount++
            return plan
        }

        override fun cancelAll() = Unit
        override fun permissionState() = permission
        var channel = ReminderChannel(sound = true, vibration = true)
        var tests = 0
        var opened = 0
        override fun notificationChannel() = channel.takeIf { channelEnabled }
        override fun openNotificationChannelSettings() { opened++ }
        override fun sendTest(): Boolean {
            tests++
            return true
        }

        override fun requestPermission(callback: (PermissionState) -> Unit) =
            callback(permission)
    }
}
