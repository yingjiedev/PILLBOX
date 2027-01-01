package com.pillbox.app.update

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pillbox.app.BuildConfig
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.feature.today.R as TodayR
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
                verifyApk = AndroidApkVerifier(app)::verify,
            ),
            saveToDownloads = if (Build.VERSION.SDK_INT >= 29) {
                AndroidUpdateFiles(app.contentResolver)::saveToDownloads
            } else null,
        )
    }
}

@Composable
internal fun UpdateDialog(
    model: UpdateViewModel,
    allowPrompt: Boolean,
    onOpenDownloads: ((Intent) -> Unit)? = null,
) {
    val context = LocalContext.current
    val resolver = context.applicationContext.contentResolver
    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(APK_MIME_TYPE)) { uri ->
        if (uri != null) model.saveDocument { apk -> AndroidUpdateFiles(resolver).saveDocument(apk, uri) }
    }
    val state = model.state
    if (state == UpdateUiState.Idle) return
    if (model.automatic && (!allowPrompt || state == UpdateUiState.Checking)) return
    val status = (state as? UpdateUiState.Checked)?.update?.status
    val available = (status as? UpdateStatus.Available)?.release
    val title = when {
        available != null -> "发现新版本"
        state == UpdateUiState.Downloading -> "下载更新"
        state is UpdateUiState.CheckFailed -> "检查更新失败"
        state is UpdateUiState.Ready -> "安装包已校验"
        state is UpdateUiState.Saved -> "安装包已保存"
        else -> "应用更新"
    }
    Dialog(onDismissRequest = model::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PillboxCard(Modifier.widthIn(max = 440.dp).padding(20.dp)) {
            val wash = Brush.verticalGradient(
                listOf(PillboxColor.HeroStart, PillboxColor.Surface),
                endY = with(LocalDensity.current) { 120.dp.toPx() },
            )
            Column(
                Modifier.background(wash).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                val scroll = remember(state) { ScrollState(0) }
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    UpdateHeader(title, available)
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
                                is UpdateStatus.Available -> {
                                    if (result.release.notes.isNotBlank()) {
                                        Text(result.release.notes, color = PillboxColor.OnSurfaceVariant)
                                    }
                                }
                            }
                        }
                        UpdateUiState.Downloading -> {
                            val progress = model.progress
                            Text(if (progress < 100) "正在下载… $progress%" else "正在校验安装包…")
                            LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                        is UpdateUiState.Ready -> UpdateMessage(state.message ?: "请选择安装包的保存位置。")
                        UpdateUiState.Saving -> {
                            UpdateMessage("正在保存安装包…")
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        is UpdateUiState.Saved -> {
                            UpdateMessage(state.message ?: if (state.inDownloads) {
                                "在「下载」中点开安装包，按提示完成更新。"
                            } else {
                                "请从保存位置打开安装包，按提示完成更新。"
                            })
                            if (state.name.isNotBlank()) {
                                Text(state.name, color = PillboxColor.Accent, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                when {
                    available != null -> UpdateActions("下载更新", "稍后再说", model::dismiss) {
                        model.download(state.update)
                    }
                    state is UpdateUiState.Ready -> UpdateActions("保存安装包", "稍后再说", model::dismiss) {
                        launchFileManager(model) { createDocument.launch(state.name) }
                    }
                    state is UpdateUiState.Saved && state.inDownloads -> UpdateActions("打开下载列表", "关闭", model::dismiss) {
                        launchFileManager(model) {
                            val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
                            if (onOpenDownloads != null) onOpenDownloads(intent) else context.startActivity(intent)
                        }
                    }
                    state is UpdateUiState.CheckFailed -> UpdateActions("重试检查", "关闭", model::dismiss, model::checkManually)
                    state == UpdateUiState.Saving -> Unit
                    state == UpdateUiState.Downloading -> DismissButton("取消下载", model::dismiss, Modifier.fillMaxWidth())
                    state == UpdateUiState.Checking -> DismissButton("取消", model::dismiss, Modifier.fillMaxWidth())
                    else -> PillboxPrimaryButton("关闭", model::dismiss)
                }
            }
        }
    }
}

@Composable
private fun UpdateHeader(title: String, release: UpdateRelease?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            if (release != null) {
                val size = Formatter.formatShortFileSize(LocalContext.current, release.size)
                Text(
                    "有时 ${release.versionName}  ·  $size",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.Accent,
                )
            }
        }
        if (release != null && LocalDensity.current.fontScale <= 1.2f) {
            Image(painterResource(TodayR.drawable.first_day_butterfly), null, Modifier.size(80.dp, 60.dp))
        }
    }
}

@Composable
private fun UpdateActions(primary: String, dismiss: String, onDismiss: () -> Unit, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 264.dp && LocalDensity.current.fontScale <= 1.2f) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                DismissButton(dismiss, onDismiss, Modifier.weight(1f))
                PillboxPrimaryButton(primary, onClick, Modifier.weight(1.4f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PillboxPrimaryButton(primary, onClick)
                DismissButton(dismiss, onDismiss, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun DismissButton(text: String, onClick: () -> Unit, modifier: Modifier) {
    TextButton(onClick, modifier.heightIn(min = 48.dp)) {
        Text(text, color = PillboxColor.OnSurfaceMuted)
    }
}

private fun launchFileManager(model: UpdateViewModel, launch: () -> Unit) {
    try {
        launch()
    } catch (_: ActivityNotFoundException) {
        model.fileManagerUnavailable()
    } catch (_: SecurityException) {
        model.fileManagerUnavailable()
    }
}

@Composable
private fun UpdateMessage(message: String) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
