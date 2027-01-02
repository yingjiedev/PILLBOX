package com.pillbox.core.data.store

import android.content.Context
import android.content.SharedPreferences
import com.pillbox.core.model.focus.BreakPhase
import com.pillbox.core.model.focus.BreakRecord
import com.pillbox.core.model.focus.BreakStore

/** 仅限当前设备的休息进度。独立文件不进入专注历史、备份和其他模块的清理范围。 */
class PreferenceBreakStore internal constructor(private val prefs: SharedPreferences) : BreakStore {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("focus_break", Context.MODE_PRIVATE),
    )

    override fun load(): BreakRecord? {
        if (!prefs.contains("id")) return null
        return try {
            require(prefs.getInt("version", 0) == 1)
            val phase = requireNotNull(prefs.getString("phase", null))
            BreakRecord(
                focusId = requireNotNull(prefs.getString("id", null)),
                focusSeconds = prefs.getInt("focus_seconds", -1),
                phase = if (phase == "HANDLED") null else BreakPhase.valueOf(phase),
                minutes = prefs.getInt("minutes", -1),
                remainingNanos = prefs.getLong("remaining", -1L),
                deadlineNanos = if (prefs.contains("deadline")) prefs.getLong("deadline", -1L) else null,
                bootCount = if (prefs.contains("boot")) prefs.getInt("boot", -1) else null,
            )
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ClassCastException) {
            null
        }
    }

    override fun save(record: BreakRecord?): Boolean {
        val edit = prefs.edit().clear()
        if (record != null) {
            edit.putInt("version", 1)
                .putString("id", record.focusId)
                .putInt("focus_seconds", record.focusSeconds)
                .putString("phase", record.phase?.name ?: "HANDLED")
                .putInt("minutes", record.minutes)
                .putLong("remaining", record.remainingNanos)
            record.deadlineNanos?.let { edit.putLong("deadline", it) }
            record.bootCount?.let { edit.putInt("boot", it) }
        }
        // 广播返回前必须确认完成标记已落盘，防止新进程再次发送同一结束提醒。
        return edit.commit()
    }
}
