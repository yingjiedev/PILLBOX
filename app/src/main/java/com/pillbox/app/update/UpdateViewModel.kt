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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class CheckFailed(val message: String) : UpdateUiState
    data class Checked(val update: CheckedUpdate, val message: String? = null) : UpdateUiState
    data object Downloading : UpdateUiState
    data class Ready(val update: CheckedUpdate, val apk: File, val message: String? = null) : UpdateUiState {
        val name get() = "Interlude-${(update.status as UpdateStatus.Available).release.tag}.apk"
    }
    data object Saving : UpdateUiState
    data class Saved(val name: String, val inDownloads: Boolean, val message: String? = null) : UpdateUiState
}

/** Activity 范围共用一次启动检查。手动检查可接管进行中的请求。 */
internal class UpdateViewModel(
    private val client: UpdateClient,
    private val saveToDownloads: ((File, String) -> String)? = null,
) : ViewModel() {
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
        if (!pendingPrompt && state != UpdateUiState.Checking && state != UpdateUiState.Downloading &&
            state != UpdateUiState.Saving
        ) check()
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
        if (state == UpdateUiState.Saving) return
        if (state == UpdateUiState.Downloading) {
            downloadJob?.cancel()
        } else {
            checkJob?.cancel()
            (state as? UpdateUiState.Ready)?.apk?.delete()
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
            if (saveToDownloads != null && state is UpdateUiState.Ready) {
                save(inDownloads = true, write = saveToDownloads)
            }
        }
    }

    fun saveDocument(write: (File) -> String) {
        save(inDownloads = false) { apk, _ -> write(apk) }
    }

    private fun save(inDownloads: Boolean, write: (File, String) -> String) {
        val current = state as? UpdateUiState.Ready ?: return
        state = UpdateUiState.Saving
        viewModelScope.launch {
            state = withContext(Dispatchers.IO) {
                try {
                    val name = write(current.apk, current.name)
                    current.apk.delete()
                    UpdateUiState.Saved(name, inDownloads)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (!current.apk.isFile) {
                        UpdateUiState.Checked(current.update, "安装包已被清理，请重新下载。")
                    } else {
                        current.copy(message = "保存失败，请检查存储空间或另选位置。")
                    }
                }
            }
        }
    }

    fun fileManagerUnavailable() {
        state = when (val current = state) {
            is UpdateUiState.Ready -> current.copy(message = "无法打开保存窗口，请检查系统文件管理器后重试。")
            is UpdateUiState.Saved -> current.copy(message = "无法打开下载列表，请手动打开文件管理器。")
            else -> current
        }
    }
}
