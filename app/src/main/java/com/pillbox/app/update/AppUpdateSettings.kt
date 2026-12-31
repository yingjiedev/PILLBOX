package com.pillbox.app.update

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.pillbox.app.BuildConfig
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.theme.PillboxColor
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun AppUpdateSettings() {
    val context = LocalContext.current
    if (BuildConfig.DEBUG) {
        UpdateCard(BuildConfig.VERSION_NAME) { Text("调试版请通过开发工具更新。") }
        return
    }
    val preferences = remember(context) { context.getSharedPreferences("app_updates", Context.MODE_PRIVATE) }
    val installer = remember(context) { AndroidUpdateInstaller(context) }
    val client = remember(context, installer) {
        AppUpdateService(
            installedCode = BuildConfig.VERSION_CODE.toLong(),
            deviceApi = Build.VERSION.SDK_INT,
            endpoints = UpdateEndpoint.configured(BuildConfig.CNB_UPDATE_REPOSITORY),
            directory = File(context.cacheDir, UPDATE_CACHE_DIR),
            verifyApk = installer::verify,
        )
    }
    val stored = preferences.getString("source", null)
    UpdateControls(
        versionName = BuildConfig.VERSION_NAME,
        client = client,
        initialSource = client.sources.find { it.name == stored } ?: UpdateSource.GITHUB,
        onSourceChanged = { preferences.edit { putString("source", it.name) } },
        onInstall = installer::open,
    )
}

private sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class CheckFailed(val message: String) : UpdateUiState
    data class Checked(val update: CheckedUpdate, val message: String? = null) : UpdateUiState
    data object Downloading : UpdateUiState
    data class Ready(val update: CheckedUpdate, val apk: File, val message: String? = null) : UpdateUiState
}

@Composable
internal fun UpdateControls(
    versionName: String,
    client: UpdateClient,
    initialSource: UpdateSource,
    onSourceChanged: (UpdateSource) -> Unit,
    onInstall: (File) -> InstallHandoff,
) {
    val scope = rememberCoroutineScope()
    var source by remember(client) { mutableStateOf(initialSource) }
    var state by remember(client) { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var downloadJob by remember(client) { mutableStateOf<Job?>(null) }
    var progress by remember(client) { mutableIntStateOf(0) }
    val busy = state == UpdateUiState.Checking || state == UpdateUiState.Downloading

    fun check() {
        if (state == UpdateUiState.Checking || state == UpdateUiState.Downloading) return
        state = UpdateUiState.Checking
        scope.launch {
            state = try {
                UpdateUiState.Checked(client.check(source))
            } catch (_: UpdateNotPublished) {
                UpdateUiState.CheckFailed("发布渠道暂未提供应用内更新，请稍后再试。")
            } catch (_: InvalidRelease) {
                UpdateUiState.CheckFailed("发布渠道提供的更新信息有误，请稍后重试。")
            } catch (_: IOException) {
                UpdateUiState.CheckFailed("无法检查更新，请检查网络后重试。")
            }
        }
    }

    fun download(update: CheckedUpdate) {
        if (state !is UpdateUiState.Checked) return
        progress = 0
        state = UpdateUiState.Downloading
        downloadJob = scope.launch {
            state = try {
                UpdateUiState.Ready(update, client.download(update) { progress = it })
            } catch (error: CancellationException) {
                state = UpdateUiState.Checked(update, "已取消下载。")
                throw error
            } catch (_: InvalidApk) {
                UpdateUiState.Checked(update, "安装包完整性校验失败，请重新下载。")
            } catch (_: RejectedApk) {
                UpdateUiState.Checked(update, "安装包与当前应用不匹配，请稍后重新检查。")
            } catch (_: UpdateStorageFailure) {
                UpdateUiState.Checked(update, "无法保存安装包，请检查设备存储空间。")
            } catch (_: IOException) {
                UpdateUiState.Checked(update, "下载失败，请检查网络后重试。")
            }
        }
    }

    UpdateCard(versionName) {
        if (client.sources.size > 1) {
            Text("首选更新源", style = MaterialTheme.typography.labelLarge)
            Column(Modifier.selectableGroup()) {
                client.sources.forEach { option ->
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(option == source, enabled = !busy, role = Role.RadioButton) {
                                if (option != source && state != UpdateUiState.Checking && state != UpdateUiState.Downloading) {
                                    source = option
                                    state = UpdateUiState.Idle
                                    onSourceChanged(option)
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = option == source, onClick = null, enabled = !busy)
                        Text(option.title)
                    }
                }
            }
        }

        when (val current = state) {
            UpdateUiState.Idle -> UpdateButton("检查更新", ::check)
            UpdateUiState.Checking -> {
                UpdateMessage("正在检查更新…")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is UpdateUiState.CheckFailed -> {
                UpdateMessage(current.message)
                UpdateButton("重试检查", ::check)
            }
            is UpdateUiState.Checked -> {
                when (val result = current.update.status) {
                    UpdateStatus.Current -> {
                        UpdateMessage("当前已是最新版本。")
                        UpdateButton("重新检查", ::check)
                    }
                    is UpdateStatus.Incompatible -> {
                        UpdateMessage("发现 ${result.release.versionName}，设备系统版本过低。")
                        UpdateButton("重新检查", ::check)
                    }
                    is UpdateStatus.Available -> {
                        UpdateMessage("发现新版本 ${result.release.versionName}")
                        Text("来源 · ${current.update.source.title}", color = PillboxColor.OnSurfaceVariant)
                        if (result.release.notes.isNotBlank()) Text(result.release.notes)
                        current.message?.let { UpdateMessage(it) }
                        UpdateButton("下载更新") { download(current.update) }
                        TextButton(onClick = ::check, modifier = Modifier.heightIn(min = 48.dp)) { Text("重新检查") }
                    }
                }
            }
            UpdateUiState.Downloading -> {
                Text(if (progress < 100) "正在下载… $progress%" else "正在校验安装包…")
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { downloadJob?.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("取消下载")
                }
            }
            is UpdateUiState.Ready -> {
                val version = (current.update.status as UpdateStatus.Available).release.versionName
                UpdateMessage("$version 已下载")
                current.message?.let { UpdateMessage(it) }
                UpdateButton("安装更新") {
                    state = when (onInstall(current.apk)) {
                        InstallHandoff.Opened -> current.copy(message = "请在系统安装界面确认更新。")
                        InstallHandoff.PermissionRequired -> current.copy(message = "在系统设置中授权后，返回此页继续安装。")
                        InstallHandoff.FileMissing -> UpdateUiState.Checked(current.update, "安装包已被清理，请重新下载。")
                        InstallHandoff.Unavailable -> current.copy(message = "无法打开系统安装器，请重试。")
                    }
                }
                TextButton(onClick = ::check, modifier = Modifier.heightIn(min = 48.dp)) { Text("重新检查") }
            }
        }
    }
}

@Composable
private fun UpdateCard(versionName: String, content: @Composable () -> Unit) {
    PillboxCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("应用更新", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text("当前版本 $versionName", color = PillboxColor.OnSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun UpdateMessage(message: String) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun UpdateButton(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) { Text(label) }
}
