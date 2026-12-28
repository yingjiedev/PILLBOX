package com.pillbox.app.reminder

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.app.navigation.PillboxTab
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderCoordinator
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderRetryFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun savedTimeRemainsVisibleAndRetryOnlySchedulesTheSavedPlan() {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val clock = FixedClock(SampleData.at(2026, 12, 7, 10, 0), ZoneId.of("Asia/Shanghai"))
        val store = InMemoryPillboxStore()
        val pillbox = PillboxService(clock, store)
        pillbox.createBoard(clock.today(), 13)
        pillbox.updateReminder(true, LocalTime.of(20, 45))
        val saved = store.records.value
        val scheduler = FailingScheduler()
        val reminder = ReminderCoordinator(clock, scheduler, pillbox)
        reminder.refresh()
        val period = PeriodService(clock, InMemoryPeriodStore(), medication = pillbox)
        val focus = FocusService(clock, InMemoryFocusStore())
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            PillboxTheme {
                PillboxApp(app.storage, pillbox, period, focus, clock, reminder = reminder)
            }
        }
        val tab = PillboxTab.MEDBOX
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithText("提醒未安排，查看设置")
            .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText("每日提醒") and isToggleable()).assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("服药提醒").assertIsDisplayed()
        compose.onNode(hasText("20:45") and hasAnySibling(hasText("提醒时间")))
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
        var failing = true
        var latest: ReminderPlan? = null

        override fun schedule(plan: ReminderPlan) {
            check(!failing) { "synthetic scheduling failure" }
            latest = plan
        }

        override fun cancelAll() = Unit
        override fun permissionState() = PermissionState.GRANTED
        override fun requestPermission(callback: (PermissionState) -> Unit) =
            callback(PermissionState.GRANTED)
    }
}
