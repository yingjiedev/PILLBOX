package com.pillbox.app.navigation

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Called only by synthetic H0 tests. Artifacts stay in the debug application's private files. */
internal fun captureHealthScreenshot(name: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    // Normal instrumentation runs on someone's device need not capture a screenshot.
    if (InstrumentationRegistry.getArguments().getString("captureH0") != "true") return
    val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
    try {
        val folder = File(instrumentation.targetContext.filesDir, "health-qa").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    } finally {
        bitmap.recycle()
    }
}
