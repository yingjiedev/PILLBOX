package com.pillbox.app.navigation

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Called only by synthetic H0 tests. Artifacts stay in the debug application's private files. */
internal fun captureHealthScreenshot(name: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    // Normal instrumentation runs on someone's device need not capture a screenshot.
    if (InstrumentationRegistry.getArguments().getString("captureH0") != "true") return
    // Compose semantics can settle before SurfaceFlinger has presented the new window.
    // Wait for the real window transition, then require a visually stable pair of captures.
    instrumentation.waitForIdleSync()
    SystemClock.sleep(900)
    var bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
    var stable = false
    repeat(12) {
        if (!stable) {
            SystemClock.sleep(250)
            val next = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            stable = bitmap.sameAs(next)
            bitmap.recycle()
            bitmap = next
        }
    }
    check(stable) { "Screenshot did not settle: $name" }
    try {
        val folder = File(instrumentation.targetContext.filesDir, "health-qa").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    } finally {
        bitmap.recycle()
    }
}
