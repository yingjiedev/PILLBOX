package com.pillbox.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.pillbox.app.reminder.ReminderIntents
import com.pillbox.core.designsystem.theme.PillboxTheme
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * 唯一的 Activity。
 *
 * 启用 edge-to-edge，内容自行处理系统栏安全区域。
 * 通知点击会带上要打开的服药日期，这里解析后交给导航层。
 */
class MainActivity : ComponentActivity() {

    /** 通知带过来的服药日期；消费后置空，避免重复跳转。 */
    private val openDate = mutableStateOf<LocalDate?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pillboxApplication = application as PillboxApplication

        // 通知权限由系统对话框授予；结果回到调度器统一处理。
        val permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            pillboxApplication.reminderScheduler.onPermissionResult(granted)
        }
        pillboxApplication.reminderScheduler.attachPermissionRequester { callback ->
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        openDate.value = ReminderIntents.extractOpenDate(intent)

        enableEdgeToEdge()
        setContent {
            PillboxTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    PillboxApp(
                        storage = pillboxApplication.storage,
                        pillbox = pillboxApplication.pillbox,
                        period = pillboxApplication.period,
                        medicationClock = pillboxApplication.medicationClock,
                        reminder = pillboxApplication.reminderCoordinator,
                        pendingDate = openDate.value,
                        onDateHandled = { openDate.value = null },
                    )
                }
            }
        }

        // 打开应用时补排窗口内的提醒，覆盖系统回收或长时间未运行的情况。
        lifecycleScope.launch {
            pillboxApplication.pillbox.awaitLoaded()
            pillboxApplication.reminderCoordinator.refresh()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openDate.value = ReminderIntents.extractOpenDate(intent)
    }
}
