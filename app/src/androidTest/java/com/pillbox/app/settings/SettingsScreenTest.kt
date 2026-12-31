package com.pillbox.app.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.store.DataOwner
import com.pillbox.core.model.store.StorageState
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
            composeRule.onAllNodesWithText("详细提醒").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("锁屏预览（示例）").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("详细提醒会在锁屏显示服药日期和药片信息", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("通用提醒").assertIsSelected()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithText("你有一条提醒").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("详细提醒").performScrollTo().assertIsNotSelected().performClick()
        composeRule.onNodeWithText("详细提醒").assertIsSelected()

        composeRule.waitUntil(5_000) { store.current.showReminderDetailsOnLockScreen }
        composeRule.onNodeWithText("12月27日\n第 14 粒（活性片）").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun clearRequiresConfirmation() {
        val owner = FakeDataOwner()
        val pills = mutableStateOf(StorageState.PENDING)
        val period = mutableStateOf(StorageState.PENDING)
        composeRule.setContent {
            PillboxTheme {
                SettingsScreen(
                    privacySettings = FakePrivacySettingsStore(),
                    dataOwner = owner,
                    pillStorageState = pills.value,
                    periodStorageState = period.value,
                    onBack = {},
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("清除本机数据").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("清除本机数据").performScrollTo().performClick()
        composeRule.onNodeWithText("清除本机数据？").assertIsDisplayed()
        assertEquals("未确认前不应清除数据", 0, owner.calls)

        composeRule.onNodeWithText("清除").performClick()
        composeRule.waitUntil(5_000) { owner.calls == 1 }
        composeRule.onNodeWithText("正在清除本机记录…").performScrollTo().assertIsDisplayed()
        composeRule.runOnIdle {
            pills.value = StorageState.SAVED
            period.value = StorageState.CLEAR_FAILED
        }
        composeRule.onNodeWithText("已清除本机数据。").assertDoesNotExist()
        composeRule.runOnIdle { period.value = StorageState.SAVED }
        composeRule.onNodeWithText("已清除本机数据。").performScrollTo().assertIsDisplayed()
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
