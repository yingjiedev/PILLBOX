package com.pillbox.app.settings

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.update.captureUpdateScreen
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.store.DataOwner
import androidx.compose.ui.test.onNodeWithTag
import kotlinx.coroutines.CompletableDeferred
import com.pillbox.core.model.store.DataClearScope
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
    fun aboutGroupsUpdatesAndStorageAndReturnsToLockPreview() {
        var checks = 0
        var exits = 0
        composeRule.setContent {
            PillboxTheme {
                SettingsScreen(
                    privacySettings = FakePrivacySettingsStore(),
                    dataOwner = FakeDataOwner(),
                    onBack = { exits++ },
                    onCheckUpdates = { checks++ },
                )
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("通用提醒").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("锁屏预览（示例）").assertIsDisplayed()
        composeRule.onNodeWithText("清除本机数据").assertDoesNotExist()
        composeRule.onNodeWithText("检查更新").assertDoesNotExist()
        composeRule.onNodeWithText("本机数据").assertDoesNotExist()
        captureUpdateScreen("settings")
        composeRule.onNodeWithText("关于有时").performScrollTo()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        composeRule.onNodeWithText("锁屏预览（示例）").assertDoesNotExist()
        composeRule.onNodeWithText("本机数据").assertExists()
        composeRule.onNodeWithText("不参与云备份与设备迁移", substring = true).assertExists()
        composeRule.onNodeWithText("首选更新源").assertDoesNotExist()
        captureUpdateScreen("about")
        composeRule.onNodeWithText("检查更新").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        assertEquals(1, checks)
        composeRule.onNodeWithContentDescription("返回").performScrollTo().performClick()
        composeRule.onNodeWithText("通用提醒").assertIsSelected()
        composeRule.onNodeWithText("关于有时").assertIsDisplayed()
        assertEquals(0, exits)
        composeRule.onNodeWithContentDescription("返回").performScrollTo().performClick()
        assertEquals(1, exits)
    }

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
        captureUpdateScreen("privacy")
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
        val saved = CompletableDeferred<Boolean>()
        composeRule.setContent {
            PillboxTheme {
                SettingsScreen(
                    privacySettings = FakePrivacySettingsStore(),
                    dataOwner = owner,
                    awaitClear = { target ->
                        assertEquals(DataClearScope.ALL, target)
                        saved.await()
                    },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithText("清除本机数据").assertDoesNotExist()
        composeRule.onNodeWithText("关于有时").performScrollTo().performClick()
        composeRule.onNodeWithText("清除本机数据").performScrollTo().performClick()
        fun action(id: String) = composeRule.onNodeWithTag("clear-$id")
        action("all").performScrollTo().performClick()
        action("dialog").assertIsDisplayed()
        action("dismiss").performScrollTo().performClick()
        action("dialog").assertDoesNotExist()
        action("all").performScrollTo().performClick()
        assertEquals("未确认前不应清除数据", 0, owner.calls)
        action("confirm").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { owner.calls == 1 }
        action("done").assertDoesNotExist()
        saved.complete(true)
        action("done").performScrollTo().assertIsDisplayed()
        assertEquals(1, owner.calls)
    }
}

internal class FakePrivacySettingsStore(
    var current: PrivacySettings = PrivacySettings(),
) : PrivacySettingsStore {

    override suspend fun settings(): PrivacySettings = current

    override suspend fun upsertSettings(settings: PrivacySettings) {
        current = settings
    }
}

internal class FakeDataOwner : DataOwner {
    var calls: Int = 0
        private set

    override suspend fun clearAll() {
        calls++
    }
}
