package com.pillbox.app.reminder

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import com.pillbox.app.MainActivity
import com.pillbox.app.R
import com.pillbox.core.model.focus.RunningSession
import com.pillbox.core.model.focus.RunningState
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 独立的静音计时通知。它既不排期也不结算，会话及结束提醒仍由专注模块管理。 */
internal class FocusTimerNotification(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val prefs = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val controls = FocusTimerControls(app)
    private val setting = MutableStateFlow(prefs.getBoolean(ENABLED, false))
    val enabled = setting.asStateFlow()
    val allowed: Boolean
        get() = try {
            manager.areNotificationsEnabled() && manager.reminderChannel(CHANNEL) != null
        } catch (_: RuntimeException) {
            false
        }

    init {
        try {
            manager.createNotificationChannel(
                // 低重要性的通知在部分系统默认锁屏上会被过滤。保留普通优先级，独立禁用声音、振动。
                NotificationChannel(CHANNEL, "专注计时", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "静音显示正在进行或已暂停的计时"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                },
            )
        } catch (_: RuntimeException) {
            // 通知服务暂不可用时，应用内计时和独立的结束提醒仍可用。
        }
    }

    data class Command(val sessionId: String, val pause: Boolean)

    @Synchronized
    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(ENABLED, value) }
        setting.value = value
        if (!value) withdraw()
    }

    @Synchronized
    fun reset() {
        setEnabled(false)
    }

    /** 只在会话状态、授权或开关变化时更新。deadlineNanos 由同一会话的单调截止点提供。 */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun sync(running: RunningSession?, deadlineNanos: Long? = null): Boolean {
        val now = SystemClock.elapsedRealtime()
        val timer = running?.let { FocusTimerReadout.of(it, now, deadlineNanos) }
        if (!setting.value || running == null || timer == null || !allowed) {
            withdraw()
            return false
        }
        return try {
            val notification = build(timer, running, now)
            manager.notify(CHANNEL, ID, notification)
            true
        } catch (_: RuntimeException) {
            // 授权可能在检查后被撤销，设备也可能拒绝自定义通知。保留应用内操作。
            withdraw()
            false
        }
    }

    private fun withdraw() {
        controls.clear()
        try {
            manager.cancel(CHANNEL, ID)
        } catch (_: RuntimeException) {
            // 即使通知服务不可用，旧凭据也已失效。
        }
    }

    fun isUnlocked(): Boolean = try {
        val guard = app.getSystemService(KeyguardManager::class.java)
        guard != null && !guard.isDeviceLocked && !guard.isKeyguardLocked
    } catch (_: RuntimeException) {
        false
    }

    /**
     * 仅在 MainActivity 通过 AppPrivacyGate 且仍处于前台后调用。
     * 按钮只打开 Activity；即使其他应用显式启动同一 Activity 也不能凭参数改变计时。
     */
    @Synchronized
    fun consumeAction(intent: Intent, running: RunningSession?): Command? {
        if (!isUnlocked() || !setting.value || !allowed || running == null) return null
        return controls.consume(intent, running)
    }

    private fun build(timer: FocusTimerReadout, running: RunningSession, now: Long): Notification {
        val open = PendingIntent.getActivity(app, OPEN_REQUEST, controls.openIntent(), PendingIntent.FLAG_IMMUTABLE)
        // 解锁时系统可能先恢复 Activity 再派发按钮。刷新同一状态不能取消在途操作。
        val flags = if (controls.hasCurrentTicket(running)) 0 else PendingIntent.FLAG_CANCEL_CURRENT
        val action = PendingIntent.getActivity(
            app, ACTION_REQUEST, controls.issue(running),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )
        fun template() = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_focus_notification)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setLocalOnly(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open)
        val redacted = template()
            .setContentTitle("有时")
            .setContentText("解锁后查看计时")
            .build()
        val builder = template()
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(redacted)
            .setContentTitle(timer.label)
            .setContentText(if (timer.paused) timer.fixedText else "点按返回专注页")
            .addAction(
                NotificationCompat.Action.Builder(timer.icon, timer.action, action)
                    .setAuthenticationRequired(true).build(),
            )
        // 系统到点撤下读数，不用后台循环，也不消耗原结束通知的投递标记。
        if (timer.countdown && !timer.paused) builder.setTimeoutAfter(timer.millis)
        val config = app.resources.configuration
        if (config.fontScale > 1.3f || config.screenWidthDp in 1..319) {
            if (!timer.paused) {
                builder.setWhen(System.currentTimeMillis() + (timer.base - now))
                    .setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(timer.countdown)
            }
        } else {
            // 收起时在读数右边操作；展开时使用系统认证操作行，避免出现两个按钮。
            builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(timer.views(app, action))
                .setCustomBigContentView(timer.views(app, null))
        }
        return builder.build()
    }

    companion object {
        const val CHANNEL = "focus_timer"
        private const val ID = 117
        private const val OPEN_REQUEST = 11701
        private const val ACTION_REQUEST = 11702
        private const val PREFERENCES = "focus_timer_settings"
        private const val ENABLED = "enabled"
    }
}

/**
 * 私有存储只保存当前按钮的凭据和匹配条件，随通知撤下或消费一起失效。
 * 同一状态的刷新沿用凭据，避免用户解锁时恰逢恢复刷新导致点击丢失。
 */
internal class FocusTimerControls(private val context: Context) {
    private val prefs = context.getSharedPreferences("focus_timer_action", Context.MODE_PRIVATE)
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    fun openIntent() = Intent(context, MainActivity::class.java).apply {
        action = FocusNotifications.OPEN_FOCUS
        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }

    fun hasCurrentTicket(running: RunningSession) = prefs.contains(TICKET) && matches(running)

    fun issue(running: RunningSession): Intent {
        val ticket = prefs.getString(TICKET, null)?.takeIf { matches(running) }
            ?: UUID.randomUUID().toString().also {
                prefs.edit {
                    putString(TICKET, it)
                    putString(SESSION, running.id)
                    putBoolean(PAUSE, running.state == RunningState.RUNNING)
                    putInt(BOOT, boot)
                }
            }
        return openIntent().putExtra(TICKET, ticket)
    }

    fun consume(intent: Intent, running: RunningSession): FocusTimerNotification.Command? {
        if (intent.action != FocusNotifications.OPEN_FOCUS) return null
        val ticket = try {
            intent.getStringExtra(TICKET)?.also { intent.removeExtra(TICKET) }
        } catch (_: RuntimeException) {
            null
        } ?: return null
        if (ticket != prefs.getString(TICKET, null) || !matches(running)) return null
        clear()
        return FocusTimerNotification.Command(running.id, pause = running.state == RunningState.RUNNING)
    }

    private fun matches(current: RunningSession) =
        prefs.getString(SESSION, null) == current.id &&
            prefs.getInt(BOOT, Int.MIN_VALUE) == boot &&
            prefs.getBoolean(PAUSE, false) == (current.state == RunningState.RUNNING) &&
            current.targetSeconds?.let { current.elapsedSeconds < it } != false

    fun clear() {
        if (prefs.contains(TICKET)) prefs.edit { this.clear() }
    }

    private companion object {
        const val TICKET = "com.pillbox.app.extra.FOCUS_TIMER_TICKET"
        const val SESSION = "session"
        const val PAUSE = "pause"
        const val BOOT = "boot"
    }
}
