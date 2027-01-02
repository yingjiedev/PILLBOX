package com.pillbox.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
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
import com.pillbox.app.reminder.FocusTimerNotification
import com.pillbox.app.reminder.OPEN_REFILL
import com.pillbox.app.reminder.ReminderNotifier
import com.pillbox.app.reminder.ReminderIntents
import com.pillbox.app.widget.ACTION_OPEN_TODAY
import com.pillbox.app.widget.TodayWidget
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.reminder.PermissionState
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

    private val openFocus = mutableStateOf(false)
    private val openRefill = mutableStateOf(false)
    private var detachPermissionRequester: (() -> Unit)? = null
    private lateinit var privacy: AppPrivacyGate
    private var mounted = false
    private var pendingEntry = true
    private val app get() = application as PillboxApplication

    private fun checkCountdownPermission(showWarning: Boolean = true) {
        if (!app.focusNotifications.status.value.enabled) return
        // 启动时已排期，只有实际弹出系统授权框才需要在回调里重新安排。
        if (app.reminderScheduler.permissionState() != PermissionState.NOT_REQUESTED) {
            if (showWarning) showAlertWarning()
            return
        }
        app.reminderScheduler.requestPermission {
            app.focusNotifications.refreshStatus()
            app.focus.refreshAlert()
            app.syncFocusTimer()
            if (showWarning) showAlertWarning()
        }
    }

    private fun showAlertWarning() {
        app.focusNotifications.status.value.warning?.let { message ->
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        privacy.resumed()
        TodayWidget.refresh(app)
        app.focusNotifications.refreshStatus()
        lifecycleScope.launch {
            app.focus.awaitLoaded()
            app.focus.refreshAlert()
            app.syncFocusTimer()
        }
        lifecycleScope.launch(Dispatchers.IO) {
            app.pillbox.awaitLoaded()
            app.refillScheduler.refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pillboxApplication = application as PillboxApplication

        // 通知权限由系统对话框授予；结果回到调度器统一处理。
        val permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            pillboxApplication.reminderScheduler.onPermissionResult(granted)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            detachPermissionRequester = pillboxApplication.reminderScheduler.attachPermissionRequester {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // 应用固定使用浅色背景，系统深色模式下也要保证状态栏图标可读。
        val lightBar = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
        enableEdgeToEdge(statusBarStyle = lightBar, navigationBarStyle = lightBar)
        privacy = AppPrivacyGate(this, ::presentApplication)

        // 打开应用时补排窗口内的提醒。
        lifecycleScope.launch {
            pillboxApplication.pillbox.awaitLoaded()
            pillboxApplication.reminderCoordinator.refresh()
        }
    }

    /** 首次挂载及后续深链都须通过验证。桌面入口按验证完成时的本地日期打开。 */
    private fun presentApplication() {
        if (pendingEntry) {
            pendingEntry = false
            openDate.value = dateToOpen(intent)
            openFocus.value = intent.action == FocusNotifications.OPEN_FOCUS
            if (openFocus.value) {
                val source = intent
                val command = Intent(source)
                lifecycleScope.launch {
                    app.focus.awaitLoaded()
                    // 系统移除锁屏时会短暂暂停并再次恢复 Activity。仅等本次入口获得焦点，
                    // 不复用导航消耗后清空的 Intent，也不在验证界面或后台操作计时。
                    var remaining = 40
                    while (intent === source && remaining-- > 0 &&
                        (!hasWindowFocus() || !privacy.acceptsActions || !app.focusTimer.isUnlocked())
                    ) {
                        delay(50)
                    }
                    if (intent !== source || !hasWindowFocus() || !privacy.acceptsActions || !app.focusStore.isLoaded) return@launch
                    val running = app.focus.todaySummary().running
                    val action = app.focusTimer.consumeAction(command, running) ?: return@launch
                    if (action.pause) app.focus.pause(action.sessionId) else app.focus.resume(action.sessionId)
                    app.syncFocusTimer()
                }
            }
            openRefill.value = intent.action == OPEN_REFILL
        }
        if (mounted) return
        mounted = true
        val pillboxApplication = app
        setContent {
            privacy.Provide {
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
                            pendingDate = openDate.value,
                            pendingFocus = openFocus.value,
                            pendingRefill = openRefill.value,
                            onRefillHandled = {
                                intent.action = null
                                openRefill.value = false
                            },
                            refillPanel = { board, dismiss ->
                                RefillPanel(board, app.medicationClock, app.refillScheduler, onPermission = {
                                    if (app.reminderScheduler.permissionState() == PermissionState.NOT_REQUESTED) {
                                        app.reminderScheduler.requestPermission { app.reminderCoordinator.refresh() }
                                    } else {
                                        app.reminderScheduler.openChannel(ReminderNotifier.CHANNEL_ID)
                                    }
                                }, onDismiss = dismiss)
                            },
                            onFocusHandled = {
                                intent.action = null
                                openFocus.value = false
                            },
                            onCountdownStarted = { checkCountdownPermission() },
                            alertSettings = {
                                FocusAlertSettings(
                                    alerts = app.focusNotifications,
                                    timer = app.focusTimer,
                                    onOpenTimer = {
                                        if (app.reminderScheduler.permissionState() == PermissionState.NOT_REQUESTED) {
                                            checkCountdownPermission(showWarning = false)
                                        } else {
                                            app.reminderScheduler.openChannel(FocusTimerNotification.CHANNEL)
                                        }
                                    },
                                    onRefresh = app.focus::refreshAlert,
                                    onOpenSound = {
                                        if (app.reminderScheduler.permissionState() == PermissionState.NOT_REQUESTED) {
                                            checkCountdownPermission(showWarning = false)
                                        } else {
                                            app.reminderScheduler.openChannel(FocusNotifications.CHANNEL)
                                        }
                                    },
                                    onExact = app.reminderScheduler::requestExactAlarmPermission,
                                )
                            },
                            onDateHandled = {
                                if (intent.action == ACTION_OPEN_TODAY) intent.action = null
                                intent.removeExtra(ReminderIntents.EXTRA_OPEN_DATE)
                                openDate.value = null
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        privacy.paused()
        super.onPause()
    }

    override fun onStop() {
        privacy.stopped()
        super.onStop()
        // 退到后台时核对到点，未到点时保存当前进度。
        (application as PillboxApplication).focus.flush()
    }

    override fun onDestroy() {
        privacy.destroy()
        detachPermissionRequester?.invoke()
        super.onDestroy()
    }

    // 桌面卡片可能已跨日，点击时才读取本地日期，不保存上次的日期。
    private fun dateToOpen(intent: Intent): LocalDate? =
        if (intent.action == ACTION_OPEN_TODAY) app.medicationClock.today()
        else ReminderIntents.extractOpenDate(intent)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Android 在 onNewIntent 后再次调用 onResume。验证前不向导航层发送任何新请求。
        pendingEntry = true
    }
}
