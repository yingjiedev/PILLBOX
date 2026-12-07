package com.pillbox.app

import android.app.Application
import com.pillbox.core.model.clock.SystemClock
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService

/**
 * 应用入口。
 *
 * 首版不做账号与登录，数据全部保存在设备本地。
 */
class PillboxApplication : Application() {
    val medicationClock = SystemClock()

    // #3 接入持久化后替换 Store。进程内由一个服务统一处理药盒写入。
    val pillbox = PillboxService(medicationClock, InMemoryPillboxStore())
}
