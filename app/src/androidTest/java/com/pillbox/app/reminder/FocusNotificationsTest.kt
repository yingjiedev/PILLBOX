package com.pillbox.app.reminder

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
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

    private fun posted() = manager.activeNotifications.filter { it.notification.channelId == FocusNotifications.CHANNEL }

    private fun awaitPosted(expected: Int, timeout: Long? = null) {
        fun ready() = posted().let {
            it.size == expected && (timeout == null || it.single().notification.timeoutAfter == timeout)
        }
        val deadline = SystemClock.elapsedRealtime() + 2_000
        while (!ready() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25)
        assertEquals(expected, posted().size)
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
            awaitPosted(1)
            assertEquals(10_000L, posted().single().notification.timeoutAfter)
            assertEquals(alarm, operation())

            alerts.notifyCompletion("active")
            awaitPosted(1, timeout = 0L)
            val completion = posted().single()
            assertEquals(0L, completion.notification.timeoutAfter)
            assertTrue(alerts.sendTest())
            awaitPosted(2)
            assertTrue(posted().any { it.key == completion.key })
            alerts.setClearing(true)
            awaitPosted(0)
            assertFalse(alerts.sendTest())
            alerts.setClearing(false)
            alerts.notifyCompletion("active")
            SystemClock.sleep(200)
            assertTrue(posted().isEmpty())
        } finally {
            alerts.setClearing(false)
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
                assertTrue(posted().isEmpty())
                return
            }
            assertNotNull(operation())
            alerts.setEnabled(false)
            assertNull(operation())
            alerts.setEnabled(true)
            alerts.notifyCompletion("test")
            awaitPosted(1)
            PlatformReminderScheduler(context, AppClock()).cancelAll()
            SystemClock.sleep(200)
            assertNotNull(posted().single().notification.contentIntent)
            alerts.setEnabled(false)
            awaitPosted(0)
            alerts.setEnabled(true)
            alerts.notifyCompletion("test")
            SystemClock.sleep(200)
            assertTrue(posted().isEmpty())
            alerts.schedule("next", deadline)
            alerts.setClearing(true)
            assertNull(operation())
            alerts.notifyCompletion("next")
            assertTrue(posted().isEmpty())
        } finally {
            alerts.setClearing(false)
            alerts.reset()
        }
    }
}
