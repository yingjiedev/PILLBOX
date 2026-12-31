package com.pillbox.app.update

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pillbox.app.BuildConfig
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.theme.PillboxColor
import java.io.File

@Composable
internal fun updateViewModel(): UpdateViewModel? {
    if (BuildConfig.DEBUG) return null
    val app = LocalContext.current.applicationContext
    return viewModel<UpdateViewModel> {
        UpdateViewModel(
            AppUpdateService(
                installedCode = BuildConfig.VERSION_CODE.toLong(),
                deviceApi = Build.VERSION.SDK_INT,
                endpoints = UpdateEndpoint.configured(BuildConfig.CNB_UPDATE_REPOSITORY),
                directory = File(app.cacheDir, UPDATE_CACHE_DIR),
                verifyApk = AndroidUpdateInstaller(app)::verify,
            ),
        )
    }
}

@Composable
internal fun UpdateDialog(
    model: UpdateViewModel,
    allowPrompt: Boolean,
    onInstall: ((File) -> InstallHandoff)? = null,
) {
    val state = model.state
    if (state == UpdateUiState.Idle) return
    if (model.automatic && (!allowPrompt || state == UpdateUiState.Checking)) return
    val context = LocalContext.current
    val installer = remember(context) { AndroidUpdateInstaller(context) }
    val status = (state as? UpdateUiState.Checked)?.update?.status
    val available = (status as? UpdateStatus.Available)?.release
    val title = when {
        available != null -> "发现新版本 ${available.versionName}"
        state is UpdateUiState.Ready -> "${(state.update.status as UpdateStatus.Available).release.versionName} 已下载"
        else -> "应用更新"
    }
    Dialog(onDismissRequest = model::dismiss) {
        PillboxCard {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    when (state) {
                        UpdateUiState.Idle -> Unit
                        UpdateUiState.Checking -> {
                            UpdateMessage("正在检查更新…")
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        is UpdateUiState.CheckFailed -> UpdateMessage(state.message)
                        is UpdateUiState.Checked -> {
                            state.message?.let { UpdateMessage(it) }
                            when (val result = state.update.status) {
                                UpdateStatus.Current -> UpdateMessage("当前已是最新版本。")
                                is UpdateStatus.Incompatible ->
                                    UpdateMessage("发现 ${result.release.versionName}，设备系统版本过低。")
                                is UpdateStatus.Available -> if (result.release.notes.isNotBlank()) {
                                    Text(result.release.notes, color = PillboxColor.OnSurfaceVariant)
                                }
                            }
                        }
                        UpdateUiState.Downloading -> {
                            val progress = model.progress
                            Text(if (progress < 100) "正在下载… $progress%" else "正在校验安装包…")
                            LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                        is UpdateUiState.Ready -> state.message?.let { UpdateMessage(it) }
                    }
                }
                when {
                    available != null ->
                        PillboxPrimaryButton("下载更新", { model.download(state.update) })
                    state is UpdateUiState.Ready ->
                        PillboxPrimaryButton("安装更新", { model.install(onInstall ?: installer::open) })
                    state is UpdateUiState.CheckFailed -> PillboxPrimaryButton("重试检查", model::checkManually)
                }
                val dismiss = when {
                    state == UpdateUiState.Downloading -> "取消下载"
                    state == UpdateUiState.Checking -> "取消"
                    available != null || state is UpdateUiState.Ready -> "稍后再说"
                    else -> "关闭"
                }
                TextButton(onClick = model::dismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(dismiss)
                }
            }
        }
    }
}

@Composable
private fun UpdateMessage(message: String) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
