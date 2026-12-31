package com.pillbox.app.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.pillbox.app.R
import com.pillbox.core.model.privacy.NotificationText
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.reminder.ReminderNotification
import java.time.LocalDate
import kotlinx.coroutines.CancellationException

/**
 * 服药提醒通知。
 *
 * 锁屏文案默认是通用措辞，是否显示日期与粒序由隐私设置决定；
 * 通知内容里不出现药名、剂量或症状。
 */
object ReminderNotifier {

    /** 通知渠道 ID。 */
    const val CHANNEL_ID: String = "pillbox_reminder"

    private const val TEST_ID = 1
    private var detailsRevision = 0L

    /** 读库期间允许关闭详情。若读取与关闭交错，旧快照只能产生通用提醒。 */
    internal suspend fun deliverWithPrivacy(
        read: suspend () -> PrivacySettings,
        deliver: (PrivacySettings) -> Unit,
    ) {
        val revision = synchronized(this) { detailsRevision }
        val settings = try {
            read()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PrivacySettings()
        }
        synchronized(this) {
            deliver(if (revision == detailsRevision) settings else PrivacySettings())
        }
    }

    /** 关闭详细内容时，已显示的详细通知也要同时撤下。 */
    @Synchronized
    fun hidePostedDetails(context: Context) {
        detailsRevision++
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter {
            it.notification.channelId == CHANNEL_ID &&
                it.notification.visibility == NotificationCompat.VISIBILITY_PUBLIC
        }.forEach { manager.cancel(it.tag, it.id) }
    }

    /** 创建通知渠道；重复调用不会重建已有渠道。 */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "每日提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "按你设置的时间提醒"
            enableVibration(true)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    // 正式提醒按日期使用无标签的 ID，试发使用独立标签，不能替代正式通知。
    internal fun cancelTest(context: Context) {
        NotificationManagerCompat.from(context).cancel(CHANNEL_ID, TEST_ID)
    }

    internal fun postTest(context: Context): Boolean = publish(
        context = context,
        text = NotificationText("测试提醒", "这是每日提醒的通知效果。"),
        showDetails = false,
        date = null,
    )

    /**
     * 发出一条服药提醒。
     *
     * @param showDetails 是否展示日期与粒序；关闭时只显示通用措辞。
     */
    fun post(
        context: Context,
        notification: ReminderNotification,
        text: NotificationText,
        showDetails: Boolean,
    ): Boolean = publish(context, text, showDetails, notification.localDate)

    private fun publish(
        context: Context,
        text: NotificationText,
        showDetails: Boolean,
        date: LocalDate?,
    ): Boolean {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        ensureChannel(appContext)
        val manager = NotificationManagerCompat.from(appContext)
        if (!manager.areNotificationsEnabled() ||
            appContext.getSystemService(NotificationManager::class.java).reminderChannel(CHANNEL_ID) == null
        ) return false
        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            // 用户未开启详细内容时，锁屏上不显示正文。
            .setVisibility(
                if (showDetails) NotificationCompat.VISIBILITY_PUBLIC
                else NotificationCompat.VISIBILITY_PRIVATE,
            )
        return try {
            if (date == null) {
                manager.notify(CHANNEL_ID, TEST_ID, builder.setTimeoutAfter(10_000L).build())
            } else {
                val id = notificationId(date)
                val open = PendingIntent.getActivity(
                    appContext, id, ReminderIntents.openDateIntent(appContext, date),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                cancelTest(appContext)
                manager.notify(id, builder.setContentIntent(open).build())
            }
            true
        } catch (_: SecurityException) {
            // 检查权限后用户仍可能在系统设置中撤销授权。
            false
        }
    }

    /** 同一日期的通知使用同一个通知 ID。 */
    private fun notificationId(date: LocalDate): Int = (date.toEpochDay().toInt() and 0x7FFFFFFF)
}
