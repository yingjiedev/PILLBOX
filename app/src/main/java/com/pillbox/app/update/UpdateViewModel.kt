package com.pillbox.app.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class CheckFailed(val message: String) : UpdateUiState
    data class Checked(val update: CheckedUpdate, val message: String? = null) : UpdateUiState
    data object Downloading : UpdateUiState
    data class Ready(val update: CheckedUpdate, val apk: File, val message: String? = null) : UpdateUiState
}

/** Activity 范围共用一次启动检查。手动检查可接管进行中的请求。 */
internal class UpdateViewModel(private val client: UpdateClient) : ViewModel() {
    var state by mutableStateOf<UpdateUiState>(UpdateUiState.Idle)
        private set
    var progress by mutableIntStateOf(0)
        private set
    var automatic by mutableStateOf(true)
        private set
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    init {
        check()
    }

    fun checkManually() {
        val pendingPrompt = automatic && state is UpdateUiState.Checked
        automatic = false
        if (!pendingPrompt && state != UpdateUiState.Checking && state != UpdateUiState.Downloading) check()
    }

    private fun check() {
        state = UpdateUiState.Checking
        checkJob = viewModelScope.launch {
            val result = try {
                UpdateUiState.Checked(client.check())
            } catch (_: UpdateNotPublished) {
                UpdateUiState.CheckFailed("暂未提供更新，请稍后再试。")
            } catch (_: InvalidRelease) {
                UpdateUiState.CheckFailed("更新信息有误，请稍后重试。")
            } catch (_: IOException) {
                UpdateUiState.CheckFailed("无法检查更新，请检查网络后重试。")
            }
            state = when {
                !automatic -> result
                result is UpdateUiState.Checked && result.update.status is UpdateStatus.Available -> result
                else -> UpdateUiState.Idle
            }
        }
    }

    fun dismiss() {
        if (state == UpdateUiState.Downloading) {
            downloadJob?.cancel()
        } else {
            checkJob?.cancel()
            state = UpdateUiState.Idle
        }
    }

    fun download(update: CheckedUpdate) {
        if (state !is UpdateUiState.Checked) return
        automatic = false
        progress = 0
        state = UpdateUiState.Downloading
        downloadJob = viewModelScope.launch {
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

    fun install(onInstall: (File) -> InstallHandoff) {
        val current = state as? UpdateUiState.Ready ?: return
        state = when (onInstall(current.apk)) {
            InstallHandoff.Opened -> current.copy(message = "请在系统安装界面确认更新。")
            InstallHandoff.PermissionRequired -> current.copy(message = "在系统设置中授权后，返回此页继续安装。")
            InstallHandoff.FileMissing -> UpdateUiState.Checked(current.update, "安装包已被清理，请重新下载。")
            InstallHandoff.Unavailable -> current.copy(message = "无法打开系统安装器，请重试。")
        }
    }
}
