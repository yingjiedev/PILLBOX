package com.pillbox.app.reminder

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.designsystem.theme.PillboxTheme
import java.io.File
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SnoozeSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun expiredNotificationOpensOnlyTheSafeFallbackAndCanClose() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val action = SnoozeAction(ZonedDateTime.now().toLocalDate(), "expired-test-token")
        val intent = ReminderIntents.snoozeIntent(context, action)
        ActivityScenario.launch<SnoozeActivity>(intent).use {
            val allowed = (context.applicationContext as com.pillbox.app.PillboxApplication)
                .reminderScheduler.notificationChannel() != null &&
                androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
            val label = if (allowed) "这条提醒已失效" else "通知已关闭，无法稍后提醒"
            compose.waitUntil(8_000) { compose.onAllNodes(androidx.compose.ui.test.hasText(label))
                .fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("snooze-10").assertDoesNotExist()
            compose.onNodeWithContentDescription("关闭").performScrollTo().performClick()
        }
    }

    @Test
    fun choicesShowTheTargetTimeAndCanBeDismissed() {
        val now = ZonedDateTime.parse("2027-01-02T21:00:00+08:00")
        val state = mutableStateOf<SnoozeUiState>(SnoozeUiState.Ready)
        var selected = 0
        var dismissed = false
        compose.setContent {
            PillboxTheme {
                SnoozeSheet(now, onSelect = {
                    selected = it
                    state.value = SnoozeUiState.Scheduled(now.toInstant().plusSeconds(it * 60L))
                }, onDismiss = { dismissed = true }, state = state.value)
            }
        }
        compose.onNodeWithContentDescription("关闭").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        for ((minutes, time) in listOf(10 to "21:10", 30 to "21:30", 60 to "22:00")) {
            compose.onNodeWithTag("snooze-$minutes").performScrollTo().assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            compose.onNodeWithText(time).assertExists()
        }
        capture("choices")
        compose.onNodeWithTag("snooze-30").performScrollTo().performClick()
        compose.onNodeWithText("已设置稍后提醒").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("21:30").assertExists()
        assertEquals(30, selected)
        capture("scheduled")
        compose.onNodeWithText("完成").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(true, dismissed)
    }

    @Test
    fun showsTomorrowAndCanRecoverFromErrorsWithoutMakingASelection() {
        val now = ZonedDateTime.parse("2027-01-02T23:40:00+08:00")
        val state = mutableStateOf<SnoozeUiState>(SnoozeUiState.Ready)
        var closed = false
        compose.setContent {
            PillboxTheme {
                SnoozeSheet(now, onSelect = { error("Unexpected selection") }, onDismiss = { closed = true },
                    state = state.value, onRetry = { state.value = SnoozeUiState.Unavailable })
            }
        }
        compose.onNodeWithText("明天 00:10").performScrollTo().assertIsDisplayed()
        capture("tomorrow")
        compose.runOnIdle { state.value = SnoozeUiState.PermissionDenied }
        compose.onNodeWithText("去设置").performScrollTo().assertHeightIsAtLeast(48.dp)
        capture("denied")
        compose.runOnIdle { state.value = SnoozeUiState.Failed }
        compose.onNodeWithText("重试").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("这条提醒已失效").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("snooze-30").assertDoesNotExist()
        capture("expired")
        compose.onNodeWithContentDescription("关闭").performScrollTo().performClick()
        assertEquals(true, closed)
    }

    private fun capture(name: String) {
        val prefix = InstrumentationRegistry.getArguments().getString("captureSnooze") ?: return
        require(prefix == "normal" || prefix == "narrow")
        compose.waitForIdle()
        val platform = InstrumentationRegistry.getInstrumentation()
        platform.waitForIdleSync()
        SystemClock.sleep(650)
        val image = checkNotNull(platform.uiAutomation.takeScreenshot())
        try {
            val dir = File(platform.targetContext.filesDir, "snooze-qa").apply { mkdirs() }
            File(dir, "$prefix-$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            image.recycle()
        }
    }
}
