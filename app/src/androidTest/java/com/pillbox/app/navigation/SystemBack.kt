package com.pillbox.app.navigation

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Deliver a real system Back to the focused window, including a Compose Dialog or bottom sheet.
 * Espresso.pressBack targets the activity root on some emulator configurations, which may not
 * have window focus while an overlay is open. Do not bypass the app's Back handler.
 */
internal fun ComposeTestRule.pressSystemBack() {
    waitForIdle()
    // The focused Android window can follow semantics/layout by a compositor frame.
    SystemClock.sleep(300)
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    ParcelFileDescriptor.AutoCloseInputStream(
        automation.executeShellCommand("input keyevent KEYCODE_BACK"),
    ).use { it.readBytes() }
    // Back is dispatched through the system window manager, not the Compose test clock.
    SystemClock.sleep(500)
    waitForIdle()
}
