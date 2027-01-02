package com.pillbox.app

import android.content.Context
import android.content.SharedPreferences
import com.pillbox.core.data.storage.DataResetFailedException
import com.pillbox.core.model.focus.FocusGoal
import com.pillbox.core.model.focus.FocusGoalStore
import com.pillbox.core.model.store.DataClearScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** 应用级单例。只写分钟数，关闭时删除偏好；共享偏好已排除系统备份和设备迁移。 */
internal class FocusGoalPreferences(private val preferences: SharedPreferences) : FocusGoalStore {
    constructor(context: Context) : this(context.getSharedPreferences("focus_daily_goal", Context.MODE_PRIVATE))

    private val current = MutableStateFlow(
        FocusGoal((preferences.all[MINUTES] as? Int)?.takeIf { FocusGoal.isValid(it) } ?: 0),
    )
    override val goal = current.asStateFlow()

    @Volatile private var generation = 0L

    override suspend fun save(value: FocusGoal): Boolean {
        val expected = generation
        return withContext(Dispatchers.IO) {
            synchronized(this@FocusGoalPreferences) {
                if (expected != generation) return@synchronized false
                val before = current.value
                if (before == value) return@synchronized true
                // commit 失败时 SharedPreferences 的内存值可能已改变，恢复旧值后才允许重试。
                if (!write(value).commit()) {
                    write(before).commit()
                    return@synchronized false
                }
                current.value = value
                true
            }
        }
    }

    private fun write(value: FocusGoal) = preferences.edit().apply {
        if (value.enabled) putInt(MINUTES, value.minutes) else remove(MINUTES)
    }

    suspend fun clearWithRecords(scope: DataClearScope, delete: suspend () -> Unit) {
        if (!scope.includes(DataClearScope.FOCUS)) return delete()
        try {
            delete()
        } catch (failure: DataResetFailedException) {
            // 删除已提交，失败的是后续摘要复位。
            clear()
            throw failure
        }
        clear()
    }

    @Synchronized
    override fun clear() {
        generation++
        preferences.edit().remove(MINUTES).apply()
        current.value = FocusGoal()
    }

    private companion object {
        const val MINUTES = "minutes"
    }
}
