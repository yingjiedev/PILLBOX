package com.pillbox.app

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

internal class AppPrivacyControls(
    val locked: Boolean,
    val hideRecents: Boolean,
    val hideToday: Boolean,
    val canLock: Boolean,
    val busy: Boolean,
    val error: String?,
    val onLock: (Boolean) -> Unit,
    val onRecents: (Boolean) -> Unit,
    val onToday: (Boolean) -> Unit,
)

internal val LocalAppPrivacy = staticCompositionLocalOf<AppPrivacyControls?> { null }

/** 只在凭据验证成功后交付首次内容或新入口。整个校验流程不接收明文凭据。 */
internal class AppPrivacyGate(
    private val activity: ComponentActivity,
    private val onAllowed: () -> Unit,
) {
    private val model = ViewModelProvider(activity)[PrivacyModel::class.java]
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private var foreground = false
    private var canLock by mutableStateOf(false)
    private var covered: Dialog? = null
    private var recovery: AlertDialog? = null
    private var protectedRecents: Boolean? = null
    private val content get() = requireNotNull(activity.findViewById<View>(android.R.id.content))

    // 注册顺序在每次 Activity 重建时保持一致，只有本次会话主动发起的请求可以接收结果。
    private val credentials = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val reason = model.state.value.request ?: return@registerForActivityResult
        val ok = it.resultCode == Activity.RESULT_OK && hasCredential()
        if (!ok && reason != CredentialReason.ENABLE) {
            // 返回键取消、验证失败或移除设备凭据都不得展示原任务。
            close()
        }
        model.complete(ok)
    }

    init {
        protect(true)
        activity.lifecycleScope.launch {
            model.state.collect { refresh() }
        }
    }

    val acceptsActions: Boolean
        get() = foreground && model.state.value.canEnter && !activity.isFinishing && !activity.isDestroyed

    fun resumed() {
        foreground = true
        canLock = hasCredential()
        refresh()
    }

    fun paused() {
        foreground = false
        if (model.state.value.requiresUnlock) cover()
    }

    fun stopped() {
        model.stop(activity.isChangingConfigurations)
    }

    fun destroy() {
        foreground = false
        recovery?.dismiss()
        covered?.dismiss()
    }

    private fun hasCredential(): Boolean = try {
        keyguard?.isDeviceSecure == true
    } catch (_: RuntimeException) {
        false
    }

    private fun refresh() {
        if (activity.isFinishing || activity.isDestroyed) return
        val access = model.state.value
        protect(access.protectRecents)
        if (!foreground) return
        when {
            access.options == null -> {
                cover()
                if (!access.busy) recover("无法读取隐私设置，请重试。")
            }
            access.request != null -> cover()
            access.canEnter -> {
                recovery?.dismiss()
                onAllowed()
                content.visibility = View.VISIBLE
                covered?.dismiss()
                covered = null
            }
            access.saving -> cover()
            else -> {
                cover()
                if (canLock) request(CredentialReason.OPEN)
                else recover("应用锁仍开启。请先在系统设置中设置锁屏密码，再返回验证。")
            }
        }
    }

    @Suppress("DEPRECATION") // 支持 API 26，无需接触设备密码或申请生物识别权限。
    private fun request(reason: CredentialReason) {
        if (!foreground || !model.start(reason)) return
        protect(true)
        cover()
        val prompt = try {
            keyguard?.createConfirmDeviceCredentialIntent(
                "有时",
                when (reason) {
                    CredentialReason.OPEN -> "请验证身份以打开有时"
                    CredentialReason.ENABLE -> "请验证身份以开启应用锁"
                    CredentialReason.DISABLE -> "请验证身份以关闭应用锁"
                },
            )
        } catch (_: RuntimeException) {
            null
        }
        if (prompt != null) {
            try {
                credentials.launch(prompt)
                return
            } catch (_: RuntimeException) {
                // 系统无法启动凭据窗口，保持原设置。
            }
        }
        canLock = false
        model.complete(false)
        if (reason != CredentialReason.ENABLE) recover("无法启动系统验证，请检查设备锁屏设置后重试。")
    }

    /** 锁定期间另设一层不透明窗口，同时遮住已有的弹窗。仅隐藏 Activity 的 Compose 根节点不够。 */
    private fun cover() {
        if (activity.isFinishing || activity.isDestroyed) return
        content.visibility = View.INVISIBLE
        if (covered != null) return
        covered = Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar).apply {
            setContentView(FrameLayout(activity).apply { setBackgroundColor(activity.getColor(R.color.pillbox_background)) })
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            setCanceledOnTouchOutside(false)
            setOnCancelListener { close() }
            show()
        }
    }

    private fun recover(message: String) {
        if (recovery?.isShowing == true || activity.isFinishing || activity.isDestroyed) return
        recovery = AlertDialog.Builder(activity)
            .setTitle("暂时无法打开有时")
            .setMessage(message)
            .setNegativeButton("退出") { _, _ -> close() }
            .setPositiveButton("重试") { dialog, _ ->
                dialog.dismiss()
                canLock = hasCredential()
                if (model.state.value.options == null) model.load() else refresh()
            }
            .setOnCancelListener { close() }
            .show()
    }

    private fun close() {
        foreground = false
        activity.intent = Intent()
        activity.finish()
    }

    private fun protect(enabled: Boolean) {
        if (protectedRecents == enabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(!enabled)
        } else {
            // 旧版没有仅针对最近任务的公开开关，保护期间也会限制普通截屏和投屏。
            if (enabled) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        protectedRecents = enabled
    }

    @Composable
    fun Provide(content: @Composable () -> Unit) {
        val access by model.state.collectAsState()
        val options = access.options ?: return
        val holder = rememberSaveableStateHolder()
        // 普通后台锁定时撤下内容及其独立窗口。仅保留原页面本来就可恢复的导航状态。
        // 用户在隐私设置中主动切换应用锁时，由不透明保护层覆盖原设置页直到验证结束。
        if (!access.canEnter && access.request != CredentialReason.ENABLE && access.request != CredentialReason.DISABLE) return
        val controls = AppPrivacyControls(
            locked = options.locked,
            hideRecents = options.hideRecents,
            hideToday = options.hideToday,
            canLock = canLock,
            busy = access.busy,
            error = access.error,
            onLock = { request(if (it) CredentialReason.ENABLE else CredentialReason.DISABLE) },
            onRecents = { model.updateDisplay(hideRecents = it) },
            onToday = { model.updateDisplay(hideToday = it) },
        )
        CompositionLocalProvider(LocalAppPrivacy provides controls) {
            holder.SaveableStateProvider("content") { content() }
        }
    }
}
