package com.pillbox.app.navigation

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Deliver one real system Back to the focused Android window, including a Dialog or sheet.
 * Espresso.pressBack targets the activity root on some emulator configurations, which may not
 * have window focus while an overlay is open. Compose's virtual test clock alone also cannot
 * settle the window manager's asynchronous focus transfer.
 */
internal fun ComposeTestRule.pressSystemBack() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val automation = instrumentation.uiAutomation
    waitForIdle()
    instrumentation.waitForIdleSync()
    automation.waitForIdle(350, 5_000)
    SystemClock.sleep(300)

    val down = SystemClock.uptimeMillis()
    val flags = KeyEvent.FLAG_FROM_SYSTEM or KeyEvent.FLAG_VIRTUAL_HARD_KEY
    fun event(action: Int) = KeyEvent(
        down, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_BACK, 0, 0,
        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_KEYBOARD,
    )
    check(automation.injectInputEvent(event(KeyEvent.ACTION_DOWN), true)) { "System Back down was not dispatched" }
    check(automation.injectInputEvent(event(KeyEvent.ACTION_UP), true)) { "System Back up was not dispatched" }

    // Do not retry the key: one system Back must achieve the originally asserted navigation.
    automation.waitForIdle(350, 5_000)
    instrumentation.waitForIdleSync()
    SystemClock.sleep(500)
    waitForIdle()
}
