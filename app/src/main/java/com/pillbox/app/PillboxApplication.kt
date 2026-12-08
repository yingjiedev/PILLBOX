package com.pillbox.app

import android.app.Application
import android.util.Log
import com.pillbox.app.reminder.PlatformReminderScheduler
import com.pillbox.core.data.storage.PillboxStorage
import com.pillbox.core.data.store.RoomPeriodStore
import com.pillbox.core.data.store.RoomPillboxStore
import com.pillbox.core.model.clock.SystemClock
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.PeriodService

/**
 * 应用入口。
 *
 * 首版不做账号与登录，数据全部保存在设备本地。
 * 存储实例与进程同生命周期，懒加载，首次访问时打开数据库。
 */
class PillboxApplication : Application() {
    val medicationClock = SystemClock()

    /** 药盒写入与读取；首次访问时打开数据库并在后台加载快照。 */
    val pillbox: PillboxService by lazy {
        PillboxService(
            clock = medicationClock,
            store = RoomPillboxStore(
                boards = storage.boards,
                logs = storage.medicationLogs,
                reminderSettings = storage.reminderSettings,
                clearAll = { storage.clearBusinessData() },
                onWriteError = { Log.e(TAG, "药盒记录写入本地库失败", it) },
            ),
        )
    }

    /** 经期写入与读取；出血区间与每日快记都落在同一份快照里。 */
    val period: PeriodService by lazy {
        PeriodService(
            clock = medicationClock,
            store = RoomPeriodStore(
                periods = storage.bleedingPeriods,
                symptoms = storage.symptomDays,
                clearAll = { storage.clearPeriodData() },
                onWriteError = { Log.e(TAG, "经期记录写入本地库失败", it) },
            ),
        )
    }

    /** 本机存储：数据库、Store 与清除数据入口。 */
    val storage: PillboxStorage by lazy {
        PillboxStorage.create(
            context = this,
            reminderScheduler = PlatformReminderScheduler(this),
        )
    }

    private companion object {
        const val TAG = "PillboxStorage"
    }
}
