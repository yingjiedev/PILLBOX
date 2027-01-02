package com.pillbox.app.reminder

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.app.RefillPanel
import com.pillbox.app.navigation.PillboxTab
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.reminder.RefillDecision
import com.pillbox.core.model.reminder.RefillSettings
import com.pillbox.core.testing.InMemoryFocusStore
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RefillFlowTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.now(zone).plusDays(2)
    private val clock = MutableClock(day.atTime(9, 0).atZone(zone).toInstant(), zone)
    private val store = InMemoryPillboxStore()
    private val pillbox = PillboxService(clock, store)
    private val dir = File(app.cacheDir, "refill-fixture").apply { mkdirs() }
    private fun scheduler() = RefillScheduler(RefillStore(dir), AndroidRefillPlatform(app), clock) {
        RefillBoard(pillbox.boardView(null).board, false, false)
    }
    private val refill = scheduler()
    private fun pending() = PendingIntent.getBroadcast(
        app, 1, Intent(app, RefillAlarmReceiver::class.java).setAction("com.pillbox.app.action.REFILL_ALARM"),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )
    private fun posted() = app.getSystemService(NotificationManager::class.java)
        .activeNotifications.singleOrNull { it.tag == RefillScheduler.NOTIFICATION_TAG }?.notification

    @Before fun setup() {
        awaitPlatformReminderTestStartup(app)
        refill.clear().getOrThrow()
        assertExpectedNotificationPermission(refill.canNotify())
        pillbox.createBoard(day, 25)
    }

    @After fun clear() {
        refill.clear().getOrThrow()
    }

    @Test fun rescheduleAndDeliveryStaySeparateFromDailyNotifications() {
        val settings = RefillSettings(true, 3, LocalTime.of(10, 0))
        val saved = refill.update(settings).getOrThrow()
        val revision = saved.state.revision
        val id = checkNotNull(saved.state.boardId)
        assertEquals(saved, scheduler().refresh().getOrThrow())
        assertEquals(refill.canNotify(), pending() != null)
        clock.advanceSeconds(3600)
        assertFalse(refill.deliver(id, revision - 1).getOrThrow())
        assertEquals(refill.canNotify(), refill.deliver(id, revision).getOrThrow())
        assertFalse(refill.deliver(id, revision).getOrThrow())
        if (refill.canNotify()) {
            compose.waitUntil(4_000) { posted() != null }
            PlatformReminderScheduler(app, clock).cancelAll()
            val note = checkNotNull(posted())
            assertEquals(Notification.VISIBILITY_PRIVATE, note.visibility)
            assertEquals("你有一条提醒", note.extras.getString(Notification.EXTRA_TITLE))
            assertEquals("打开「有时」，查看准备事项", note.extras.getString(Notification.EXTRA_TEXT))
        }
        assertNull(pending())
        refill.decide(id, revision, RefillDecision.IGNORED).getOrThrow()
        compose.waitUntil(4_000) { posted() == null }
        assertEquals(RefillDecision.IGNORED, scheduler().read().getOrThrow().state.decision)
        refill.clear().getOrThrow()
        assertEquals(RefillSnapshot(), scheduler().read().getOrThrow())
    }

    @Test fun openFromBoardAndPrepareWithoutChangingLogsOrDailySettings() {
        val before = store.records.value
        val period = PeriodService(clock, InMemoryPeriodStore())
        val focus = FocusService(clock, InMemoryFocusStore())
        compose.setContent {
            PillboxTheme {
                PillboxApp(app.storage, pillbox, period, focus, clock, refillPanel = { board, dismiss ->
                    RefillPanel(board, clock, refill, {}, dismiss)
                })
            }
        }
        val tab = PillboxTab.MEDBOX
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
        val entry = compose.onNodeWithText("备药提醒").performScrollTo().assertHeightIsAtLeast(48.dp)
        capture("entry")
        entry.performClick()
        val toggle = compose.onNodeWithTag("refill-toggle")
        compose.waitForIdle()
        toggle.performScrollTo().performClick()
        compose.waitUntil(5_000) { refill.read().getOrThrow().settings?.enabled == true }
        toggle.assertIsOn()
        compose.onNodeWithTag("refill-days-3").performScrollTo().assertIsSelected()
        if (!refill.canNotify()) compose.onNodeWithTag("refill-permission").performScrollTo().assertIsDisplayed()
        capture("panel")
        compose.onNodeWithTag("refill-days-1").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(5_000) { refill.read().getOrThrow().settings?.daysBefore == 1 }
        compose.onNodeWithTag("refill-prepared").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(5_000) { refill.read().getOrThrow().state.decision == RefillDecision.PREPARED }
        compose.waitForIdle()
        compose.onNodeWithTag("refill-sheet").assertDoesNotExist()
        assertNull(pending())
        assertEquals(before, store.records.value)
    }

    @Test fun notificationOpensCurrentBoardAndIgnoreLeavesDailyPlanIntact() {
        pillbox.updateReminder(true, LocalTime.of(19, 30))
        val before = store.records.value
        val period = PeriodService(clock, InMemoryPeriodStore())
        val focus = FocusService(clock, InMemoryFocusStore())
        compose.setContent {
            PillboxTheme {
                PillboxApp(app.storage, pillbox, period, focus, clock, pendingRefill = true,
                    refillPanel = { board, dismiss -> RefillPanel(board, clock, refill, {}, dismiss) })
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag("refill-ignore"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("refill-ignore").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(5_000) { refill.read().getOrThrow().state.decision == RefillDecision.IGNORED }
        compose.onNodeWithText("本板记录").performScrollTo().assertIsDisplayed()
        assertEquals(before, store.records.value)
    }

    private fun capture(name: String) {
        val variant = InstrumentationRegistry.getArguments().getString("captureRefill") ?: return
        compose.waitForIdle()
        SystemClock.sleep(550)
        val bitmap = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        val folder = File(app.filesDir, "refill-qa").apply { mkdirs() }
        File(folder, "refill-$variant-$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }
}
