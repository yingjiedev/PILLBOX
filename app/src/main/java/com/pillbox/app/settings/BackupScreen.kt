package com.pillbox.app.settings

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import com.pillbox.app.BackupTransfer
import com.pillbox.app.PillboxApplication
import com.pillbox.app.RestoreDraft
import com.pillbox.core.data.backup.BackupFile
import com.pillbox.core.data.backup.BackupRestoreException
import com.pillbox.core.data.backup.BackupRestoreFailure
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.component.PillboxPageBackground
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.component.PillboxSectionTitle
import com.pillbox.core.designsystem.theme.PillboxColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

private enum class Picker { CREATE, OPEN }

/** 仅 Activity 内存持有。系统文件选择器会让应用锁撤下导航树，不能把口令交给 SavedState。 */
internal class BackupScreenModel(
    private val exportFile: suspend (Uri, CharArray) -> Unit,
    private val inspectFile: suspend (Uri, CharArray) -> RestoreDraft,
    private val restoreRecords: suspend (RestoreDraft, Set<String>) -> Boolean,
) : ViewModel() {
    private var picker by mutableStateOf<Picker?>(null)
    private var password: CharArray? = null
    private var source: Uri? = null
    private var working by mutableStateOf(false)
    private var discardResult = false
    var destination by mutableStateOf<Uri?>(null)
        private set
    var selectedSource by mutableStateOf<Uri?>(null)
        private set
    var restoring by mutableStateOf(false)
        private set
    var draft by mutableStateOf<RestoreDraft?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var restored by mutableStateOf(false)
        private set
    val waiting get() = picker != null
    val busy get() = working || waiting || destination != null || selectedSource != null

    fun chooseSave(secret: CharArray, launch: () -> Unit) {
        if (busy || restoring) {
            secret.fill('\u0000')
            return
        }
        password = secret
        pick(Picker.CREATE, launch)
    }

    fun chooseRestore(launch: () -> Unit) {
        if (!busy && draft == null) pick(Picker.OPEN, launch)
    }

    private fun pick(kind: Picker, launch: () -> Unit) {
        message = null
        error = null
        picker = kind
        try {
            launch()
        } catch (_: RuntimeException) {
            clearPending()
            error = "无法打开系统文件选择器，请检查文件应用后重试。"
        }
    }

    fun created(uri: Uri?) {
        if (picker != Picker.CREATE) return
        picker = null
        if (uri?.scheme == "content") {
            destination = uri
        } else {
            clearPending()
            if (uri == null) message = "已取消保存。" else error = "该位置不可用，请重新选择。"
        }
    }

    fun opened(uri: Uri?) {
        if (picker != Picker.OPEN) return
        picker = null
        when {
            uri == null -> message = "已取消选择。"
            uri.scheme != "content" -> error = "无法读取该位置，请重新选择。"
            else -> selectedSource = uri
        }
    }

    // 文件结果可能早于解锁到达。只在核对页面重新进入前台后取走口令和 URI。
    fun acceptSelectedFile() {
        selectedSource?.let {
            source = it
            selectedSource = null
            restoring = true
            return
        }
        val uri = destination ?: return
        val secret = password ?: return
        password = null
        destination = null
        runTransfer(secret, "未能完整保存备份，请检查存储空间，删除未完成的文件后重试。") {
            exportFile(uri, secret)
            message = "已保存加密备份，请妥善保管文件和口令。"
        }
    }

    fun inspect(secret: CharArray) {
        val uri = source
        if (uri == null || busy || draft != null) {
            secret.fill('\u0000')
            return
        }
        runTransfer(secret, "无法读取备份，请检查文件和口令后重试。") {
            draft = inspectFile(uri, secret)
        }
    }

    fun confirm(chosen: Set<String>) {
        val current = draft ?: return
        if (busy) return
        runTransfer(null, "无法确认导入结果，重试时会再次核对本机记录。") {
            val layoutSaved = restoreRecords(current, chosen.toSet())
            clearRestore()
            message = if (layoutSaved) "备份已导入。" else "记录已导入，今日卡片顺序未能保存，请在设置中重新整理。"
            restored = true
        }
    }

    fun consumeRestored() { restored = false }

    private fun runTransfer(secret: CharArray?, fallback: String, block: suspend () -> Unit) {
        working = true
        error = null
        message = null
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: BackupFile.Invalid) {
                error = when (failure.reason) {
                    BackupFile.Reason.UNKNOWN_FILE -> "未识别出有时备份，请重新选择文件。"
                    BackupFile.Reason.VERSION_UNSUPPORTED -> "当前版本不支持此备份，请更新应用后重试。"
                    BackupFile.Reason.TOO_LARGE -> "备份文件过大，请选择其他文件。"
                    BackupFile.Reason.CANNOT_OPEN -> "口令不正确或文件已损坏，请检查后重试。"
                }
            } catch (failure: BackupRestoreException) {
                error = when (failure.reason) {
                    BackupRestoreFailure.LOCAL_CHANGED, BackupRestoreFailure.INVALID_SELECTION -> {
                        draft = null
                        "本机记录或选择有变化，请重新输入口令并核对。"
                    }
                    BackupRestoreFailure.FOCUS_RUNNING -> {
                        draft = null
                        "有专注正在进行或暂停，请先结束专注，再重新核对备份。"
                    }
                    BackupRestoreFailure.INVALID_CONTENT -> {
                        draft = null
                        "无法导入此备份，请检查文件后重新选择。"
                    }
                    BackupRestoreFailure.STORAGE -> "本机存储操作失败，请检查空间后重试。"
                }
            } catch (_: Exception) {
                // URI、密钥错误和 SQL 异常可能含有敏感信息。
                error = fallback
            } finally {
                secret?.fill('\u0000')
                working = false
                if (discardResult) {
                    discardResult = false
                    cancel()
                }
            }
        }
    }

    private fun clearPending() {
        password?.fill('\u0000')
        password = null
        destination = null
        selectedSource = null
        picker = null
    }

    private fun clearRestore() {
        source = null
        draft = null
        restoring = false
    }

    fun cancel() {
        if (working) return
        clearPending()
        clearRestore()
        message = null
        error = null
    }

    fun leave() {
        // 只有系统文件窗口暂时接管时才保留请求。离开核对页后不再保留晚到的解密结果。
        if (working) discardResult = true else if (!busy) cancel()
    }

    override fun onCleared() {
        clearPending()
        clearRestore()
    }
}

@Composable
private fun backupScreenModel(): BackupScreenModel {
    val activity = LocalActivity.current as ComponentActivity
    val app = activity.application as PillboxApplication
    return viewModel<BackupScreenModel>(viewModelStoreOwner = activity) {
        val transfer = BackupTransfer(app)
        BackupScreenModel(transfer::export, transfer::inspect, transfer::restore)
    }
}

@Composable
internal fun BackupScreen(
    onBack: () -> Unit,
    onRestored: () -> Unit,
    model: BackupScreenModel = backupScreenModel(),
    onCreateDocument: (() -> Unit)? = null,
    onOpenDocument: (() -> Unit)? = null,
) {
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    val create = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"), model::created,
    )
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), model::opened)
    LaunchedEffect(model, model.destination, model.selectedSource, model.restored, owner) {
        owner.lifecycle.withResumed {
            model.acceptSelectedFile()
            if (model.restored) {
                model.consumeRestored()
                onRestored()
            }
        }
    }
    DisposableEffect(model, activity) {
        onDispose {
            // 切到系统文件窗口或旋转时等待返回。主动退出及系统销毁另有显式清理。
            if (activity?.isChangingConfigurations != true) model.leave()
        }
    }

    val review = model.draft
    if (review != null) {
        key(review) {
            BackupReview(review.preview, model.busy, model.error, model::confirm, model::cancel)
        }
        return
    }
    val restoring = model.restoring
    val back: () -> Unit = {
        if (!model.busy || model.waiting) {
            val leave = !restoring && !model.waiting
            model.cancel()
            if (leave) onBack()
        }
    }
    BackHandler(onBack = back)
    key(restoring) {
        BackupForm(
            model = model,
            back = back,
            create = onCreateDocument ?: { create.launch("youshi-backup.pbxf") },
            open = onOpenDocument ?: { open.launch(arrayOf("*/*")) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BackupForm(model: BackupScreenModel, back: () -> Unit, create: () -> Unit, open: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val focus = LocalFocusManager.current
    val restoring = model.restoring
    // 不使用 rememberTextFieldState，避免把口令放入可保存状态。
    val first = remember { TextFieldState() }
    val second = remember { TextFieldState() }
    fun clearInput() {
        first.edit { replace(0, length, "") }
        second.edit { replace(0, length, "") }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) clearInput()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            clearInput()
        }
    }
    val enough = first.text.isNewPassphrase()
    val same = first.text.isNotEmpty() && first.text.contentEquals(second.text)
    val valid = if (restoring) first.text.isNotEmpty() else enough && same
    val busy = model.busy
    val scroll = rememberScrollState()
    LaunchedEffect(model.error, model.message) {
        if (model.error != null || model.message != null) scroll.scrollTo(0)
    }
    PillboxPageBackground {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = back, enabled = !busy || model.waiting,
                    modifier = Modifier.size(48.dp).testTag("transfer-back"),
                ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
                Text(
                    if (restoring) "恢复备份" else "备份与恢复",
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge,
                )
            }
            Column(
                Modifier.weight(1f).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val failure = model.error
                val status = failure ?: model.message
                if (status != null) {
                    Text(
                        status,
                        Modifier.padding(horizontal = 6.dp)
                            .testTag(if (failure != null) "transfer-error" else "transfer-message")
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (failure != null) MaterialTheme.colorScheme.error else PillboxColor.Recorded,
                    )
                }
                PillboxCard {
                    Column(
                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PillboxEntryIcon(EntrySymbol.Privacy)
                            PillboxSectionTitle(if (restoring) "已选择备份文件" else "导出 1 个加密文件")
                        }
                        TransferDetail(
                            if (restoring) "输入创建备份时的口令，先核对记录和冲突。确认导入前不会改动本机记录。"
                            else "包含药盒、经期、专注记录与偏好。\n不含未结束的专注、应用锁或设备权限。",
                        )
                    }
                }
                PillboxCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillboxSectionTitle(if (restoring) "输入备份口令" else "设置备份口令")
                        PassphraseField(
                            first, "输入口令", if (restoring) "restore-password" else "password",
                            checked = !restoring && enough, enabled = !busy,
                        )
                        if (!restoring) {
                            PassphraseField(second, "再次输入", "repeat", checked = enough && same, enabled = !busy)
                            val mismatch = second.text.isNotEmpty() && !same
                            Text(
                                if (mismatch) "两次输入的口令不一致。" else "请使用至少 8 个字符，不能全为空格。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (mismatch) MaterialTheme.colorScheme.error else PillboxColor.OnSurfaceVariant,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.WarningAmber, null, Modifier.size(20.dp), tint = PillboxColor.Accent)
                                Text(
                                    "请自行保管口令，遗失后无法恢复备份。",
                                    style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnAccentContainer,
                                )
                            }
                        }
                    }
                }
                PillboxCard {
                    Row(
                        Modifier.fillMaxWidth().testTag("transfer-open")
                            .clickable(enabled = !busy, role = Role.Button) {
                                focus.clearFocus(force = true)
                                clearInput()
                                model.chooseRestore(open)
                            }.heightIn(min = 54.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Outlined.FolderOpen, null, tint = PillboxColor.Accent)
                        Text(
                            if (restoring) "重新选择文件" else "从备份文件恢复",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                        )
                        Icon(Icons.Outlined.ChevronRight, null, tint = PillboxColor.OnSurfaceMuted)
                    }
                }
                if (!restoring) TransferDetail("请在系统文件中选择本机保存位置。", Modifier.padding(start = 6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (restoring || model.waiting) {
                    TextButton(
                        onClick = back, enabled = !busy || model.waiting,
                        modifier = Modifier.testTag("transfer-cancel").heightIn(min = 48.dp),
                    ) { Text("取消") }
                }
                PillboxPrimaryButton(
                    text = when {
                        model.waiting -> "等待选择文件…"
                        restoring && busy -> "正在读取…"
                        busy -> "正在保存…"
                        restoring -> "核对备份"
                        else -> "选择保存位置"
                    },
                    onClick = {
                        val value = first.text
                        val currentValid = if (restoring) value.isNotEmpty()
                            else value.isNewPassphrase() && value.contentEquals(second.text)
                        if (!model.busy && currentValid) {
                            focus.clearFocus(force = true)
                            val secret = CharArray(value.length) { index -> value[index] }
                            clearInput()
                            if (restoring) model.inspect(secret) else model.chooseSave(secret, create)
                        }
                    },
                    enabled = valid && !busy,
                    modifier = Modifier.weight(1f).testTag(if (restoring) "transfer-inspect" else "transfer-save"),
                )
            }
        }
    }
}

private fun CharSequence.isNewPassphrase(): Boolean =
    isNotBlank() && Character.codePointCount(this, 0, length) >= 8

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PassphraseField(
    state: TextFieldState,
    label: String,
    tag: String,
    checked: Boolean,
    enabled: Boolean,
) {
    val large = LocalDensity.current.fontScale > 1.3f
    BasicSecureTextField(
        state = state,
        enabled = enabled,
        textObfuscationMode = TextObfuscationMode.Hidden,
        modifier = Modifier.fillMaxWidth().testTag("transfer-$tag").semantics { contentDescription = label },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = PillboxColor.OnSurface),
        cursorBrush = SolidColor(PillboxColor.Accent),
        decorator = { input ->
            Column(
                Modifier.fillMaxWidth().background(PillboxColor.LightAction, MaterialTheme.shapes.small)
                    .padding(horizontal = 12.dp, vertical = if (large) 6.dp else 0.dp),
            ) {
                if (large) TransferDetail(label)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!large) TransferDetail(label)
                    Column(Modifier.weight(1f)) { input() }
                    if (checked) Icon(
                        Icons.Outlined.CheckCircle, null, tint = PillboxColor.Recorded, modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
    )
}

@Composable
private fun TransferDetail(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
}
