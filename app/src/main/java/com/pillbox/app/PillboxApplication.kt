package com.pillbox.app

import android.app.Application
import com.pillbox.app.reminder.PlatformReminderScheduler
import com.pillbox.core.data.storage.PillboxStorage

/**
 * 应用入口。
 *
 * 首版不做账号与登录，数据全部保存在设备本地。
 * 存储实例与进程同生命周期，懒加载，首次访问时打开数据库。
 */
class PillboxApplication : Application() {

    /** 本机存储：数据库、Store 与清除数据入口。 */
    val storage: PillboxStorage by lazy {
        PillboxStorage.create(
            context = this,
            reminderScheduler = PlatformReminderScheduler(this),
        )
    }
}
