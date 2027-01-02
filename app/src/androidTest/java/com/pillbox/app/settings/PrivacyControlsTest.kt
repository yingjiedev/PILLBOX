package com.pillbox.app.settings

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.designsystem.theme.PillboxTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivacyControlsTest {
    @get:Rule val compose = createComposeRule()

    private fun row(id: String) = compose.onNodeWithTag("privacy-$id")
        .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    @Test
    fun independentPreferencesSurviveLockAndItsForcedPreviewCover() {
        var locked by mutableStateOf(false)
        var recents by mutableStateOf(false)
        var today by mutableStateOf(false)
        var back = false
        compose.setContent {
            PillboxTheme {
                PrivacyControls(locked, recents, today, true, false, null,
                    { locked = it }, { recents = it }, { today = it }, { back = true })
            }
        }
        row("lock").assertIsOff()
        row("recents").assertIsOff()
        row("today").assertIsOff()
        capture("controls")
        row("lock").performClick()
        row("recents").assertIsOn().assertIsNotEnabled()
        row("today").assertIsOff().performClick()
        row("today").assertIsOn()
        row("preview-today")
        compose.onNodeWithText("出血第 2 天", substring = true, useUnmergedTree = true).assertDoesNotExist()
        capture("preview")
        row("lock").performClick()
        row("recents").assertIsOff().assertIsEnabled().performClick()
        row("recents").assertIsOn()
        row("today").assertIsOn()
        row("back").performClick()
        compose.runOnIdle { assertTrue(back && today && recents && !locked) }
    }

    @Test
    fun deviceWithoutCredentialsStillAllowsIndependentDisplayOptionsAndRetryMessage() {
        compose.setContent {
            PillboxTheme {
                PrivacyControls(false, false, false, false, false, "隐私设置未保存，请重试。",
                    { error("disabled") }, {}, {}, {})
            }
        }
        row("lock").assertIsNotEnabled().assertIsOff()
        compose.onNodeWithText("请先设置设备锁屏密码", substring = true).assertExists()
        row("recents").assertIsEnabled()
        row("today").assertIsEnabled()
        compose.onNodeWithTag("privacy-error").performScrollTo().assertIsDisplayed()
        capture("unavailable")
        compose.onNodeWithTag("privacy-recovery").performScrollTo().assertIsDisplayed()
        row("back").assertIsEnabled()
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("capturePrivacy") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(350)
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            val dir = File(instrumentation.targetContext.filesDir, "privacy-qa").apply { mkdirs() }
            File(dir, "privacy-$name.png").outputStream().use {
                check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }
}
