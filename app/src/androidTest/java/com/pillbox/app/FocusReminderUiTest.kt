package com.pillbox.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.reminder.FocusPermissions
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.reminder.PermissionState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FocusReminderUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun narrowLargeFontSwitchAndPermissionActionsRemainAccessible() {
        val initial = FocusPermissions(true, PermissionState.DENIED, channel = true, exact = false)
        val actions = mutableListOf<String>()
        compose.setContent {
            val scale = Density(LocalDensity.current.density, 2f)
            CompositionLocalProvider(LocalDensity provides scale) {
                PillboxTheme {
                    Box(Modifier.sizeIn(maxWidth = 320.dp)) {
                        var state by remember { mutableStateOf(initial) }
                        FocusReminderEntry(
                            state = state,
                            warningOnly = false,
                            onToggle = { state = state.copy(enabled = it) },
                            onPermission = { actions.add("notification") },
                            onExact = { actions.add("exact") },
                            onChannel = { actions.add("channel") },
                            onRetry = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText(requireNotNull(initial.warning)).assertIsDisplayed().performClick()
        val toggle = compose.onNodeWithText("倒计时到点提醒")
        toggle.performScrollTo().assertIsOn().assertHeightIsAtLeast(48.dp).performClick()
        toggle.assertIsOff().performClick()
        listOf("打开应用通知设置", "允许精确闹钟", "通知、声音和振动").forEach {
            compose.onNodeWithText(it).performScrollTo().assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp).performClick()
        }
        compose.onNodeWithText("完成").performClick()
        compose.runOnIdle { assertEquals(listOf("notification", "exact", "channel"), actions) }
    }
}
