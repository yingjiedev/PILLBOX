package com.pillbox.app.reminder

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.MainActivity
import com.pillbox.app.R
import com.pillbox.core.model.focus.RunningSession
import com.pillbox.core.model.focus.RunningState
import java.time.Instant
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 使用合成会话测试实际的通知服务和 RemoteViews，不主动执行任何计时命令。 */
@RunWith(AndroidJUnit4::class)
class FocusTimerNotificationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val timer = FocusTimerNotification(context)
    private val intents = FocusTimerControls(context)
    private val active = RunningSession(
        "synthetic-timer", LocalDate.of(2027, 1, 25), Instant.EPOCH, 390, RunningState.RUNNING, 1500,
    )
    private val paused = active.copy(state = RunningState.PAUSED)

    @Before
    fun setup() {
        awaitPlatformReminderTestStartup(context)
        timer.reset()
        assertExpectedNotificationPermission(timer.allowed)
    }

    @After
    fun cleanup() {
        timer.reset()
    }

    @Test
    fun explicitBodyAndForgedOrRepeatedActionsCannotMutateTheSession() {
        val open = intents.openIntent()
        assertEquals(MainActivity::class.java.name, open.component?.className)
        assertEquals(FocusNotifications.OPEN_FOCUS, open.action)
        assertNull(open.extras)
        val valid = intents.issue(active)
        val replay = Intent(valid)
        assertFalse(valid.hasExtra(FocusNotifications.SESSION))
        assertFalse(valid.hasExtra(FocusNotifications.DEADLINE))
        assertNull(intents.consume(open, active))
        val forged = intents.openIntent().putExtra("com.pillbox.app.extra.FOCUS_TIMER_TICKET", "forged")
            .putExtra(FocusNotifications.SESSION, active.id)
        assertNull(intents.consume(forged, active))
        // 冷启动从私有偏好读取当前凭据；同一会话的刷新不能吞掉正在解锁的请求。
        val restored = FocusTimerControls(context)
        restored.issue(active.copy(elapsedSeconds = 405))
        assertEquals(FocusTimerNotification.Command(active.id, true), restored.consume(valid, active))
        assertNull(restored.consume(replay, active))
        assertNull(restored.consume(valid, active))
        val resume = restored.issue(paused)
        assertEquals(FocusTimerNotification.Command(paused.id, false), restored.consume(resume, paused))
    }

    @Test
    fun changedModeNewIdExpiredCountdownOrDisabledSettingInvalidatesControls() {
        val old = intents.issue(active)
        assertNull(intents.consume(Intent(old), paused))
        assertNull(intents.consume(Intent(old), active.copy(id = "next")))
        assertNull(intents.consume(Intent(old), active.copy(elapsedSeconds = 1500)))
        intents.issue(paused)
        intents.issue(active)
        assertNull(intents.consume(old, active))
        val beforeSwitch = intents.issue(active)
        val next = active.copy(id = "next")
        intents.issue(next)
        assertNull(intents.consume(beforeSwitch, next))
        val disabled = intents.issue(next)
        assertNull(timer.consumeAction(Intent(disabled), next))
        timer.setEnabled(false)
        assertNull(intents.consume(disabled, next))
    }

    @Test
    fun compactRemoteViewsUseSystemClockAndStaticPausedReadout() {
        val control = PendingIntent.getActivity(
            context, 11720, intents.issue(active), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
        )
        try {
            instrumentation.runOnMainSync {
                val now = SystemClock.elapsedRealtime()
                val parent = FrameLayout(context)
                val timer = requireNotNull(FocusTimerReadout.of(active, now))
                val row = timer.views(context, control).apply(context, parent)
                val clock = row.findViewById<Chronometer>(R.id.focus_timer_clock)
                assertEquals(now + 1_110_000L, clock.base)
                assertTrue(clock.isCountDown)
                assertEquals(View.VISIBLE, clock.visibility)
                assertEquals(View.GONE, row.findViewById<View>(R.id.focus_timer_fixed).visibility)
                val action = row.findViewById<TextView>(R.id.focus_timer_control)
                assertEquals("暂停", action.text.toString())
                assertEquals("解锁后暂停", action.contentDescription)
                assertTrue(action.hasOnClickListeners())
                val frozen = requireNotNull(FocusTimerReadout.of(paused, now)).views(context, control)
                frozen.reapply(context, row)
                assertEquals(View.GONE, clock.visibility)
                val value = row.findViewById<TextView>(R.id.focus_timer_fixed)
                assertEquals(View.VISIBLE, value.visibility)
                assertEquals("18:30", value.text.toString())
                assertEquals("继续", action.text.toString())
                val free = requireNotNull(FocusTimerReadout.of(active.copy(targetSeconds = null), now))
                free.views(context, null).reapply(context, row)
                assertEquals(View.VISIBLE, clock.visibility)
                assertEquals(now - 390_000L, clock.base)
                assertFalse(clock.isCountDown)
                assertEquals(View.GONE, action.visibility)
            }
        } finally {
            control.cancel()
        }
    }

    @Test
    fun timerRequiresOptInAndPermissionAndReplacesOnlyItsOwnNotification() {
        assertFalse(timer.enabled.value)
        assertFalse(timer.sync(active))
        awaitTitle(null)
        timer.setEnabled(true)
        assertTrue(FocusTimerNotification(context).enabled.value)
        if (!timer.allowed) {
            assertFalse(timer.sync(active))
            assertFalse(timer.sync(paused))
            assertNull(timer.consumeAction(intents.issue(active), active))
            awaitTitle(null)
            return
        }
        assertTrue(timer.sync(active))
        val running = requireNotNull(awaitTitle("计时中 · 剩余"))
        assertEquals(1_110_000L, running.timeoutAfter)
        assertEquals(Notification.VISIBILITY_PRIVATE, running.visibility)
        assertTrue(running.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(running.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        val redacted = requireNotNull(running.publicVersion)
        assertEquals("有时", redacted.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("解锁后查看计时", redacted.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue(redacted.actions.isNullOrEmpty())
        val action = running.actions.single()
        assertEquals("暂停", action.title.toString())
        assertTrue(timer.sync(active.copy(elapsedSeconds = 391)))
        val refreshed = requireNotNull(awaitTitle("计时中 · 剩余"))
        assertEquals(action.actionIntent, refreshed.actions.single().actionIntent)
        assertNotNull(running.contentIntent)
        assertNotEquals(running.contentIntent, action.actionIntent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertTrue(action.isAuthenticationRequired)
            assertTrue(action.actionIntent.isActivity)
            assertTrue(action.actionIntent.isImmutable)
        }
        assertTrue(timer.sync(paused))
        val stopped = requireNotNull(awaitTitle("已暂停 · 剩余"))
        assertEquals(0L, stopped.timeoutAfter)
        assertEquals("18:30", stopped.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("继续", stopped.actions.single().title.toString())
        assertNotEquals(action.actionIntent, stopped.actions.single().actionIntent)
        assertTrue(timer.sync(active.copy(targetSeconds = null)))
        assertEquals(0L, requireNotNull(awaitTitle("计时中 · 已用")).timeoutAfter)
        assertFalse(timer.sync(null))
        awaitTitle(null)
        assertTrue(timer.sync(active))
        awaitTitle("计时中 · 剩余")
        timer.reset()
        awaitTitle(null)
        assertFalse(timer.enabled.value)
    }

    @Test
    fun trialOnCompletionChannelRemainsIndependentOfTimerLifecycle() {
        val endings = FocusNotifications(context)
        if (!timer.allowed || !endings.status.value.allowed || !endings.status.value.enabled) return
        fun completion() = manager.activeNotifications.singleOrNull {
            it.notification.channelId == FocusNotifications.CHANNEL && it.id == 1
        }
        assertTrue(endings.sendTest())
        try {
            waitFor { completion() != null }
            val key = requireNotNull(completion()).key
            timer.setEnabled(true)
            assertTrue(timer.sync(active))
            awaitTitle("计时中 · 剩余")
            assertFalse(timer.sync(active, 1L))
            awaitTitle(null)
            assertEquals(key, completion()?.key)
            assertTrue(timer.sync(paused))
            awaitTitle("已暂停 · 剩余")
            timer.setEnabled(false)
            awaitTitle(null)
            assertEquals(key, completion()?.key)
        } finally {
            manager.cancel(FocusNotifications.CHANNEL, 1)
        }
    }

    private fun awaitTitle(title: String?): Notification? {
        fun timers() = manager.activeNotifications.filter {
            it.tag == FocusTimerNotification.CHANNEL && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
        }
        waitFor {
            val rows = timers()
            if (title == null) rows.isEmpty() else rows.size == 1 &&
                rows.single().notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == title
        }
        return timers().singleOrNull()?.notification
    }

    private fun waitFor(ready: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 3_000
        while (!ready() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25)
        assertTrue("系统通知状态未按预期更新", ready())
    }
}
