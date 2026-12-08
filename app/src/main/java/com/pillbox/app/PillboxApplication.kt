package com.pillbox.app

import android.app.Application
import com.pillbox.app.reminder.PlatformReminderScheduler
import com.pillbox.core.data.storage.PillboxStorage
import com.pillbox.core.data.store.RoomFocusStore
import com.pillbox.core.data.store.RoomPillboxStore
import com.pillbox.core.model.clock.SystemClock
import com.pillbox.core.model.clock.SystemMonotonicTimer
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.PillboxService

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

    /** 专注计时与会话；运行态从本地快照恢复，计时用单调时钟推进。 */
    val focus: FocusService by lazy {
        FocusService(
            clock = medicationClock,
            store = RoomFocusStore(storage.focusSessions),
            timer = SystemMonotonicTimer(),
        )
    }
}
