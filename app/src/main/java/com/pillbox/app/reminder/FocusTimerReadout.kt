package com.pillbox.app.reminder

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.RemoteViews
import com.pillbox.app.R
import com.pillbox.core.model.focus.RunningSession
import com.pillbox.core.model.focus.RunningState
import java.util.Locale
import kotlin.math.roundToInt

/** 仅用于绘制。计时基准与 AlarmManager 均使用包含休眠的 elapsedRealtime。 */
internal data class FocusTimerReadout private constructor(
    val countdown: Boolean,
    val paused: Boolean,
    val millis: Long,
    val base: Long,
    val fraction: Float?,
) {
    val label: String
        get() = (if (paused) "已暂停" else "计时中") + (if (countdown) " · 剩余" else " · 已用")
    val action: String get() = if (paused) "继续" else "暂停"
    val icon: Int get() = if (paused) R.drawable.ic_focus_timer_resume else R.drawable.ic_focus_timer_pause
    val fixedText: String
        get() {
            val seconds = millis / 1000
            return if (seconds >= 3600) {
                String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            } else {
                String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
            }
        }

    fun views(context: Context, control: PendingIntent?) =
        RemoteViews(context.packageName, R.layout.notification_focus_timer).apply {
            setImageViewBitmap(R.id.focus_timer_ring, ring(context))
            setTextViewText(R.id.focus_timer_label, label)
            setViewVisibility(R.id.focus_timer_clock, if (paused) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.focus_timer_fixed, if (paused) View.VISIBLE else View.GONE)
            setChronometerCountDown(R.id.focus_timer_clock, countdown)
            setChronometer(R.id.focus_timer_clock, base, null, !paused)
            if (paused) setTextViewText(R.id.focus_timer_fixed, fixedText)
            setViewVisibility(R.id.focus_timer_control, if (control == null) View.GONE else View.VISIBLE)
            if (control != null) {
                setTextViewText(R.id.focus_timer_control, action)
                setTextViewCompoundDrawablesRelative(R.id.focus_timer_control, icon, 0, 0, 0)
                setContentDescription(R.id.focus_timer_control, "解锁后$action")
                setOnClickPendingIntent(R.id.focus_timer_control, control)
            }
        }

    // 圆环只表示此次通知刷新时的快照，秒数由系统 Chronometer 自行推进。中间标志从 25 dp 缩至 16 dp。
    private fun ring(context: Context): Bitmap {
        val density = context.resources.displayMetrics.density
        val side = (42 * density).roundToInt()
        val center = side / 2f
        val width = 3f * density
        val color = 0xFFA42F5B.toInt()
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            this.color = 0xFFEEDFE6.toInt()
        }
        canvas.drawCircle(center, center, center - width / 2, paint)
        if (fraction != null) {
            paint.color = color
            canvas.drawArc(width / 2, width / 2, side - width / 2, side - width / 2, -90f, 360f * fraction, false, paint)
        }
        val start = (center - 8 * density).roundToInt()
        context.getDrawable(R.drawable.ic_focus_notification)?.mutate()?.apply {
            setTint(color)
            setBounds(start, start, side - start, side - start)
            draw(canvas)
        }
        return bitmap
    }

    companion object {
        fun of(running: RunningSession, now: Long, deadlineNanos: Long? = null): FocusTimerReadout? {
            val target = running.targetSeconds?.times(1000L)
            val elapsed = running.elapsedSeconds * 1000L
            val paused = running.state == RunningState.PAUSED
            if (elapsed < 0 || running.id.isBlank() || (target != null && elapsed >= target)) return null
            val millis = when {
                target == null -> elapsed
                paused || deadlineNanos == null -> target - elapsed
                deadlineNanos <= 0 -> return null
                else -> ((deadlineNanos - 1) / 1_000_000 + 1 - now).coerceAtMost(target)
            }
            if (target != null && millis <= 0) return null
            return FocusTimerReadout(
                countdown = target != null,
                paused = paused,
                millis = millis,
                base = if (target == null) now - millis else now + millis,
                fraction = target?.let { (1f - millis.toFloat() / it).coerceIn(0f, 1f) },
            )
        }
    }
}
