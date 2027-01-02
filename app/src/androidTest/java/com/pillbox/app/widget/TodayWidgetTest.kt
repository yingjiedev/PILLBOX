package com.pillbox.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.PillboxApplication
import com.pillbox.app.R
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillState
import com.pillbox.core.model.medbox.PillTodaySummary
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TodayWidgetTest {
    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()

    @Test
    fun statusDoesNotDistinguishTakenFromNotTakenOrDiscloseMissingData() {
        fun status(record: PillRecordState) = widgetStatus(PillTodaySummary.Configured(
            PillState("synthetic", 15, PillKind.ACTIVE, LocalDate.of(2027, 1, 15), record, LocalTime.of(21, 30)),
        ))
        assertEquals(WidgetStatus.OPEN, widgetStatus(null))
        assertEquals(WidgetStatus.OPEN, widgetStatus(PillTodaySummary.NotConfigured))
        assertEquals(WidgetStatus.OPEN, widgetStatus(PillTodaySummary.NoPlanForToday))
        assertEquals(WidgetStatus.WAITING, status(PillRecordState.NotRecorded))
        assertEquals(WidgetStatus.DONE, status(PillRecordState.Taken(Instant.EPOCH, 480)))
        assertEquals(WidgetStatus.DONE, status(PillRecordState.NotTaken))
    }

    @Test
    fun launcherCanDiscoverHomeScreenProviderWithPrivateInitialLayout() {
        val provider = ComponentName(app, TodayWidgetProvider::class.java)
        val info = AppWidgetManager.getInstance(app).installedProviders.single { it.provider == provider }
        assertEquals(R.layout.widget_today, info.initialLayout)
        assertTrue(info.updatePeriodMillis >= 1_800_000)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val preview = View.inflate(app, info.initialLayout, null)
            assertEquals("打开查看", preview.findViewById<TextView>(R.id.widget_status).text.toString())
        }
    }

    @Test
    fun appLockOverridesTheWidgetPreferenceIncludingItsSpokenAction() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (status in WidgetStatus.entries) {
                val view = TodayWidget.views(app, 0, status, hidden = false, locked = true)
                    .apply(app, FrameLayout(app))
                assertEquals("打开查看", view.findViewById<TextView>(R.id.widget_status).text.toString())
                assertEquals("打开有时，查看今日", view.contentDescription.toString())
                assertEquals(view.contentDescription, view.findViewById<View>(R.id.widget_privacy).contentDescription)
            }
        }
    }

    @Test
    fun visibleAndSpokenLabelsAreGenericAndPrivacySwitchIsIndependent() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (size in listOf(110, 156, 230)) {
                checkView(size, WidgetStatus.WAITING, false, "待记录", "waiting")
                checkView(size, WidgetStatus.DONE, false, "已记录", "done")
                checkView(size, WidgetStatus.DONE, true, "打开查看", "hidden")
                checkView(size, WidgetStatus.OPEN, false, "打开查看", "empty")
            }
        }
    }

    private fun checkView(size: Int, status: WidgetStatus, hidden: Boolean, label: String, name: String) {
        val view = TodayWidget.views(app, 0, status, hidden).apply(app, FrameLayout(app))
        val density = app.resources.displayMetrics.density
        val px = (size * density).toInt()
        val spec = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, px, px)
        val description = if (label == "打开查看") "打开有时，查看今日" else "今日，$label，打开有时"
        assertEquals(description, view.contentDescription.toString())
        assertTrue(view.hasOnClickListeners())
        val eye = view.findViewById<View>(R.id.widget_privacy)
        assertTrue(eye.hasOnClickListeners() && eye.isFocusable)
        assertTrue(eye.height >= (48 * density).toInt() && eye.width >= (48 * density).toInt())
        assertEquals(if (hidden) "显示今日记录状态" else "隐藏今日记录状态", eye.contentDescription.toString())
        val statusView = view.findViewById<TextView>(R.id.widget_status)
        assertEquals(label, statusView.text.toString())
        for (text in listOf(statusView, view.findViewById<TextView>(R.id.widget_title))) {
            assertTrue(text.layout.getLineEnd(0) == text.text.length)
            assertTrue(text.layout.getLineWidth(0) <= text.width + 1)
        }
        if (InstrumentationRegistry.getArguments().getString("captureWidget") == "true" && size != 110) {
            val image = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val dir = File(app.filesDir, "widget-qa").apply { mkdirs() }
            val prefix = if (size == 156) "widget" else "large-widget"
            File(dir, "$prefix-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
