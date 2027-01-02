package com.pillbox.app

import android.app.Application
import com.pillbox.core.model.store.DataClearScope
import android.provider.Settings
import android.util.Log
import com.pillbox.app.reminder.FocusNotifications
import com.pillbox.app.reminder.FocusTimerNotification
import com.pillbox.app.reminder.PlatformReminderScheduler
import com.pillbox.app.reminder.RefillBoard
import com.pillbox.app.reminder.RefillScheduler
import com.pillbox.app.reminder.ReminderNotifier
import com.pillbox.app.reminder.ReminderRescheduleWorker
import com.pillbox.app.widget.TodayWidget
import com.pillbox.core.data.storage.PillboxStorage
import com.pillbox.core.data.storage.DataResetFailedException
import com.pillbox.core.data.store.RoomFocusStore
import com.pillbox.core.data.store.PreferenceBreakStore
import com.pillbox.core.data.store.RoomPeriodStore
import com.pillbox.core.data.store.RoomPillboxStore
import com.pillbox.core.model.clock.SystemClock
import com.pillbox.core.model.clock.MonotonicTimer
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.BreakService
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.reminder.ReminderCoordinator
import com.pillbox.core.model.store.StorageState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 应用入口。
 *
 * 首版不做账号与登录，数据全部保存在设备本地。
 * 存储实例与进程同生命周期，懒加载，首次访问时打开数据库。
 */
class PillboxApplication : Application() {
    val medicationClock = SystemClock()

    /** 平台通知调度：排期、取消与权限。 */
    val reminderScheduler: PlatformReminderScheduler by lazy {
        PlatformReminderScheduler(this, medicationClock)
    }

    internal val refillScheduler: RefillScheduler by lazy {
        RefillScheduler(this, medicationClock) {
            if (pillbox.storageState.value != StorageState.SAVED) null else {
                val board = pillbox.boardView(null).board
                RefillBoard(board, nextBoardConfirmed = false, planEnded = board?.lastPlannedDate != null)
            }
        }
    }

    internal val pillboxStore by lazy {
        RoomPillboxStore(
            boards = storage.boards,
            logs = storage.medicationLogs,
            reminderSettings = storage.reminderSettings,
            clearAll = storage::clearMedicationData,
            transaction = storage::writeSnapshot,
            onWriteError = {
                Log.e(TAG, "药盒存储操作失败")
                TodayWidget.refresh(this)
            },
            onSaved = {
                TodayWidget.refresh(this)
                reminderCoordinator.refresh()
                refillScheduler.refresh()
            },
        )
    }

    /** 药盒写入与读取；首次访问时打开数据库并在后台加载快照。 */
    val pillbox: PillboxService by lazy {
        PillboxService(
            clock = medicationClock,
            store = pillboxStore,
            onRemindersChanged = { reminderCoordinator.refresh() },
        )
    }

    internal val periodStore by lazy {
        RoomPeriodStore(
            periods = storage.bleedingPeriods,
            symptoms = storage.symptomDays,
            amounts = storage.bleedingAmounts,
            notes = storage.privateNotes,
            commonSymptoms = storage.commonSymptoms,
            endChecks = storage.endChecks,
            clearAll = { storage.clearPeriodData() },
            transaction = storage::writeSnapshot,
            onWriteError = { Log.e(TAG, "经期存储操作失败") },
        )
    }

    /** 经期写入与读取；出血区间与每日快记都落在同一份快照里。 */
    val period: PeriodService by lazy {
        PeriodService(
            clock = medicationClock,
            store = periodStore,
            // 只读服药状态：服药期间以实际记录为主，估算只作参考。
            medication = pillbox,
        )
    }

    /** 本机存储：数据库、Store 与清除数据入口。 */
    val storage: PillboxStorage by lazy {
        PillboxStorage.create(
            context = this,
            reminderScheduler = reminderScheduler,
            clearScope = { scope, clear ->
                val medication = scope.includes(DataClearScope.MEDBOX)
                val timer = scope.includes(DataClearScope.FOCUS)
                suspend fun clearRecords() {
                    if (timer) focusTags.duringReplacement { focusGoals.clearWithRecords(scope, clear) }
                    else clear()
                }
                suspend fun clearSelected() {
                    try {
                        if (timer) focusNotifications.setClearing(true)
                        if (!medication) {
                            clearRecords()
                            return
                        }
                        var deleted = false
                        try {
                            TodayWidget.beginClear(this@PillboxApplication)
                            withContext(Dispatchers.IO) { refillScheduler.beginClear() }
                            clearRecords()
                            deleted = true
                        } catch (failure: DataResetFailedException) {
                            deleted = true
                            throw failure
                        } finally {
                            try {
                                withContext(NonCancellable + Dispatchers.IO) {
                                    if (deleted) {
                                        getSharedPreferences(YESTERDAY_PREFS, MODE_PRIVATE).edit().clear().apply()
                                        if (scope == DataClearScope.ALL) {
                                            TodayCardPreferences(this@PillboxApplication).clear()
                                        }
                                    }
                                    refillScheduler.finishClear(deleted)
                                    if (!deleted) refillScheduler.refresh()
                                }
                            } finally {
                                TodayWidget.finishClear(this@PillboxApplication)
                            }
                        }
                    } finally {
                        if (timer) {
                            focusNotifications.setClearing(false)
                            focus.refreshAlert()
                        }
                    }
                }
                try {
                    if (medication) reminderCoordinator.whileClearingData { clearSelected() }
                    else clearSelected()
                } catch (failure: DataResetFailedException) {
                    if (timer) focusTimer.reset()
                    throw failure
                }
                if (timer) focusTimer.reset()
            },
        )
    }

    internal val focusTags by lazy { RoomFocusTags(storage.focusTags) }
    internal val focusGoals by lazy { FocusGoalPreferences(this) }
    internal val focusTimer by lazy { FocusTimerNotification(this) }
    val focusNotifications by lazy { FocusNotifications(this) }
    internal val focusStore by lazy { RoomFocusStore(storage.focusSessions) }

    /** 专注计时与会话；运行态从本地快照恢复，计时用单调时钟推进。 */
    val focus: FocusService by lazy {
        val boot = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
        // 共用包含休眠时间的单调时钟，两个计时器的截止点不会漂移。
        val elapsed = object : MonotonicTimer {
            override fun nowNanos(): Long = android.os.SystemClock.elapsedRealtimeNanos()
        }
        FocusService(
            clock = medicationClock,
            store = focusStore,
            bootCount = boot,
            alerts = focusNotifications,
            timer = elapsed,
            breaks = BreakService(PreferenceBreakStore(this), elapsed, boot, focusNotifications.breakAlerts),
        )
    }

    /** 提醒协调：把设置与药板计划换算成平台排期。 */
    val reminderCoordinator: ReminderCoordinator by lazy {
        ReminderCoordinator(
            clock = medicationClock,
            scheduler = reminderScheduler,
            pillbox = pillbox,
            onScheduleFailure = { Log.w(TAG, "系统提醒安排未完成") },
        )
    }

    override fun onCreate() {
        super.onCreate()
        observeFocusTimer(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
        ReminderNotifier.ensureChannel(this)
        ReminderRescheduleWorker.enqueue(this)
    }

    private companion object {
        const val TAG = "PillboxStorage"
    }
}

internal const val YESTERDAY_PREFS = "today_yesterday_prompt"
