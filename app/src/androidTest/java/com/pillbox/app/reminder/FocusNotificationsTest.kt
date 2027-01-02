package com.pillbox.app.reminder

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.model.clock.SystemClock as AppClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FocusNotificationsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alerts = FocusNotifications(context)

    @Before
    fun awaitInitialReconciliation() {
        awaitPlatformReminderTestStartup(context)
        alerts.refreshStatus()
        assertExpectedNotificationPermission(alerts.status.value.allowed)
    }

    private fun operation() = PendingIntent.getBroadcast(
        context, 0, Intent(context, FocusAlarmReceiver::class.java),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun channelNotifications() =
        manager.activeNotifications.filter { it.notification.channelId == FocusNotifications.CHANNEL }

    // Android can post a synthetic group summary on behalf of the app. It is
    // not another trial or completion notification. Count actual children and
    // verify their exact IDs and timeouts, without ignoring duplicates.
    private fun posted() = channelNotifications().filterNot {
        it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
    }

    private fun awaitPosted(expected: Map<Int, Long>) {
        fun ready(): Boolean {
            val children = posted()
            return children.size == expected.size &&
                children.associate { it.id to it.notification.timeoutAfter } == expected &&
                (expected.isNotEmpty() || channelNotifications().isEmpty())
        }
        val deadline = SystemClock.elapsedRealtime() + 2_000
        while (!ready() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25)
        if (expected.size == 2 && ready()) {
            // Allow the system's asynchronous grouping to settle and ensure both
            // child notifications survive; the summary itself is device-dependent.
            val settleDeadline = SystemClock.elapsedRealtime() + 750
            while (SystemClock.elapsedRealtime() < settleDeadline) {
                assertTrue("Both app notifications remain present during system grouping", ready())
                SystemClock.sleep(25)
            }
        }
        val raw = channelNotifications()
        Log.i("FocusNotificationsTest", "expected=$expected actual=" + raw.joinToString {
            "id=${it.id},tag=${it.tag},flags=${it.notification.flags},timeout=${it.notification.timeoutAfter}," +
                "summary=${it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0}"
        })
        val children = posted()
        assertEquals(expected.size, children.size)
        assertEquals(expected, children.associate { it.id to it.notification.timeoutAfter })
        if (expected.isEmpty()) assertTrue("No orphan group summaries", channelNotifications().isEmpty())
    }

    @Test
    fun testNotificationLeavesAlarmAndCompletionIntact() {
        alerts.reset()
        try {
            alerts.setEnabled(false)
            assertFalse(alerts.sendTest())
            alerts.setEnabled(true)
            if (!alerts.status.value.allowed) {
                assertFalse(alerts.sendTest())
                return
            }
            alerts.schedule("active", SystemClock.elapsedRealtimeNanos() + 120_000_000_000L)
            val alarm = operation()
            assertNotNull(alarm)
            assertTrue(alerts.sendTest())
            awaitPosted(mapOf(1 to 10_000L))
            assertEquals(10_000L, posted().single().notification.timeoutAfter)
            assertEquals(alarm, operation())

            alerts.notifyCompletion("active")
            awaitPosted(mapOf(0 to 0L))
            val completion = posted().single()
            assertEquals(0L, completion.notification.timeoutAfter)
            assertTrue(alerts.sendTest())
            awaitPosted(mapOf(0 to 0L, 1 to 10_000L))
            assertTrue(posted().any { it.key == completion.key })
            alerts.setClearing(true)
            awaitPosted(emptyMap())
            assertFalse(alerts.sendTest())
            alerts.setClearing(false)
            alerts.notifyCompletion("active")
            SystemClock.sleep(200)
            assertTrue(channelNotifications().isEmpty())
        } finally {
            alerts.setClearing(false)
            alerts.reset()
        }
    }

    @Test
    fun breakAlarmAndCompletionAreIndependentAndHonourNotificationSettings() {
        val rest = alerts.breakAlerts
        fun restAlarm() = PendingIntent.getBroadcast(
            context, 0, Intent(context, FocusAlarmReceiver::class.java).setAction(FocusNotifications.BREAK_ALARM),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        val deadline = SystemClock.elapsedRealtimeNanos() + 300_000_000_000L
        alerts.reset()
        try {
            rest.schedule("round", deadline)
            if (!alerts.status.value.allowed) {
                assertNull(restAlarm())
                rest.notifyCompletion("round")
                awaitPosted(emptyMap())
                return
            }
            val alarm = requireNotNull(restAlarm())
            alerts.schedule("focus", deadline)
            assertTrue(alarm != operation())
            alerts.cancel()
            assertEquals(alarm, restAlarm())
            rest.cancel()
            assertNull(restAlarm())
            alerts.notifyCompletion("round")
            awaitPosted(mapOf(0 to 0L))
            rest.schedule("round", deadline)
            awaitPosted(emptyMap())
            rest.cancel()
            rest.notifyCompletion("round")
            awaitPosted(mapOf(FocusNotifications.BREAK_ID to 0L))
            val notification = posted().single().notification
            assertEquals("休息结束", notification.extras.getCharSequence(Notification.EXTRA_TITLE))
            assertNotNull(notification.contentIntent)
            PlatformReminderScheduler(context, AppClock()).cancelAll()
            awaitPosted(mapOf(FocusNotifications.BREAK_ID to 0L))
            rest.reset()
            awaitPosted(emptyMap())
            rest.notifyCompletion("round")
            rest.schedule("next", deadline)
            assertNotNull(restAlarm())
            alerts.setEnabled(false)
            assertNull(restAlarm())
            rest.notifyCompletion("next")
            awaitPosted(emptyMap())
        } finally {
            alerts.reset()
        }
    }

    @Test
    fun permissionAndSettingControlScheduleAndMedicationCannotDismissFocus() {
        alerts.reset()
        val deadline = SystemClock.elapsedRealtimeNanos() + 120_000_000_000L
        try {
            alerts.setEnabled(false)
            alerts.schedule("test", deadline)
            assertNull(operation())
            alerts.setEnabled(true)
            alerts.schedule("test", deadline)
            if (!alerts.status.value.allowed) {
                assertNull(operation())
                alerts.notifyCompletion("test")
                assertTrue(channelNotifications().isEmpty())
                return
            }
            assertNotNull(operation())
            alerts.setEnabled(false)
            assertNull(operation())
            alerts.setEnabled(true)
            alerts.notifyCompletion("test")
            awaitPosted(mapOf(0 to 0L))
            PlatformReminderScheduler(context, AppClock()).cancelAll()
            SystemClock.sleep(200)
            assertNotNull(posted().single().notification.contentIntent)
            alerts.setEnabled(false)
            awaitPosted(emptyMap())
            alerts.setEnabled(true)
            alerts.notifyCompletion("test")
            SystemClock.sleep(200)
            assertTrue(channelNotifications().isEmpty())
            alerts.schedule("next", deadline)
            alerts.setClearing(true)
            assertNull(operation())
            alerts.notifyCompletion("next")
            assertTrue(channelNotifications().isEmpty())
        } finally {
            alerts.setClearing(false)
            alerts.reset()
        }
    }
}
