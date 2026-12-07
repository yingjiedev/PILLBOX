package com.pillbox.app.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.store.DataOwner
import com.pillbox.core.model.store.PrivacySettingsStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 设置页的关键交互：默认关闭、开关落库、清除前必须确认。
 */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun switchDefaultsOffAndSavesToggle() {
        val store = FakePrivacySettingsStore()
        composeRule.setContent {
            PillboxTheme {
                SettingsScreen(
                    privacySettings = store,
                    dataOwner = FakeDataOwner(),
                    onBack = {},
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("锁屏通知显示详细内容").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("锁屏通知显示详细内容").assertIsOff().performClick()
        composeRule.onNodeWithText("锁屏通知显示详细内容").assertIsOn()

        composeRule.waitUntil(5_000) { store.current.showReminderDetailsOnLockScreen }
    }

    @Test
    fun clearRequiresConfirmation() {
        val owner = FakeDataOwner()
        composeRule.setContent {
            PillboxTheme {
                SettingsScreen(
                    privacySettings = FakePrivacySettingsStore(),
                    dataOwner = owner,
                    onBack = {},
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("清除本机数据").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("清除本机数据").performClick()
        composeRule.onNodeWithText("清除本机数据？").assertIsDisplayed()
        assertEquals("未确认前不应清除数据", 0, owner.calls)

        composeRule.onNodeWithText("清除").performClick()
        composeRule.waitUntil(5_000) { owner.calls == 1 }
        composeRule.onNodeWithText("已清除本机数据。").assertIsDisplayed()
    }

    private class FakePrivacySettingsStore(
        var current: PrivacySettings = PrivacySettings(),
    ) : PrivacySettingsStore {

        override suspend fun settings(): PrivacySettings = current

        override suspend fun upsertSettings(settings: PrivacySettings) {
            current = settings
        }
    }

    private class FakeDataOwner : DataOwner {
        var calls: Int = 0
            private set

        override suspend fun clearAll() {
            calls++
        }
    }
}
