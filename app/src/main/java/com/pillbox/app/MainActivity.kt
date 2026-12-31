package com.pillbox.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.pillbox.app.reminder.FocusNotifications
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

    /** 两种通知路由互斥，消费后复位，避免重复跳转。 */
    private val openFocus = mutableStateOf(false)
    private val openDate = mutableStateOf<LocalDate?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pillboxApplication = application as PillboxApplication

        // 通知权限由系统对话框授予；结果回到调度器统一处理。
        val permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            pillboxApplication.reminderScheduler.onPermissionResult(granted)
            pillboxApplication.focus.refreshReminder()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pillboxApplication.reminderScheduler.attachPermissionRequester {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        openFocus.value = intent.action == FocusNotifications.OPEN
        openDate.value = if (openFocus.value) null else ReminderIntents.extractOpenDate(intent)

        // 应用固定使用浅色背景，系统深色模式下也要保证状态栏图标可读。
        val lightBar = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
        enableEdgeToEdge(statusBarStyle = lightBar, navigationBarStyle = lightBar)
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
                        focus = pillboxApplication.focus,
                        medicationClock = pillboxApplication.medicationClock,
                        reminder = pillboxApplication.reminderCoordinator,
                        focusNotifications = pillboxApplication.focusNotifications,
                        pendingFocus = openFocus.value,
                        onFocusHandled = {
                            intent.action = null
                            openFocus.value = false
                        },
                        pendingDate = openDate.value,
                        onDateHandled = {
                            intent.removeExtra(ReminderIntents.EXTRA_OPEN_DATE)
                            openDate.value = null
                        },
                    )
                }
            }
        }

        // 打开应用时补排窗口内的提醒。
        lifecycleScope.launch {
            pillboxApplication.pillbox.awaitLoaded()
            pillboxApplication.reminderCoordinator.refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        val focus = (application as PillboxApplication).focus
        lifecycleScope.launch {
            focus.awaitLoaded()
            focus.refreshReminder()
        }
    }

    override fun onStop() {
        super.onStop()
        // 退到后台时核对到点，未到点时保存当前进度。
        (application as PillboxApplication).focus.flush()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFocus.value = intent.action == FocusNotifications.OPEN
        openDate.value = if (openFocus.value) null else ReminderIntents.extractOpenDate(intent)
    }
}
