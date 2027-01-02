package com.pillbox.app

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pillbox.app.widget.TodayWidget
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 本机保护独立于可清除、导出的业务数据。文件缺失表示首次使用，损坏时保持遮挡。 */
internal object AppPrivacyPreferences {
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "app-privacy-v1"))
    // singleTop 仍可能在不同任务中产生多个 Activity。共享偏好，不共享验证结果。
    private val updates = MutableStateFlow<AppPrivacyOptions?>(null)
    val changes = updates.asStateFlow()

    @Synchronized
    fun read(context: Context): AppPrivacyOptions {
        val file = file(context)
        val stream = try {
            file.openRead()
        } catch (missing: FileNotFoundException) {
            if (file.baseFile.exists() || !context.noBackupFilesDir.canRead()) throw missing
            return AppPrivacyOptions()
        }
        return stream.use {
            val bits = it.read()
            if (bits !in 0..7 || it.read() != (bits xor 255) || it.read() != -1) throw IOException()
            AppPrivacyOptions(locked = bits and 1 != 0, hideRecents = bits and 2 != 0, hideToday = bits and 4 != 0)
        }
    }

    @Synchronized
    fun write(context: Context, options: AppPrivacyOptions, expected: AppPrivacyOptions? = null) {
        // 旧窗口的显示设置不能覆盖另一窗口刚开启的应用锁。
        if (expected != null && read(context) != expected) return
        val file = file(context)
        val stream = file.startWrite()
        try {
            val bits = (if (options.locked) 1 else 0) or (if (options.hideRecents) 2 else 0) or
                (if (options.hideToday) 4 else 0)
            stream.write(bits)
            stream.write(bits xor 255)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
        if (read(context) != options) throw IOException()
        updates.value = options
    }
}

/** 仅跨本 Activity 的配置变更保留验证请求。进程重建从未验证态开始。 */
internal class PrivacyModel(application: Application) : AndroidViewModel(application) {
    private val mutable = MutableStateFlow(PrivacyAccess())
    val state = mutable.asStateFlow()
    private val context get() = getApplication<Application>()

    init {
        load()
        viewModelScope.launch {
            AppPrivacyPreferences.changes.collect { options ->
                if (options != null && !mutable.value.busy) {
                    mutable.value = mutable.value.externalChange(options)
                }
            }
        }
    }

    fun load() {
        if (mutable.value.busy || mutable.value.options != null) return
        mutable.value = PrivacyAccess(saving = true)
        viewModelScope.launch {
            val actual = withContext(Dispatchers.IO) { readOptions() }
            mutable.value = mutable.value.saved(actual, failed = actual == null)
        }
    }

    private fun readOptions(): AppPrivacyOptions? = try {
        AppPrivacyPreferences.read(context)
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: Exception) {
        null
    }

    fun stop(changingConfiguration: Boolean) {
        mutable.value = mutable.value.stopped(changingConfiguration)
    }

    fun start(reason: CredentialReason): Boolean {
        val previous = mutable.value
        val requested = previous.start(reason)
        if (requested == previous) return false
        mutable.value = requested
        return true
    }

    fun complete(success: Boolean) {
        val previous = mutable.value
        val reason = previous.request ?: return
        mutable.value = previous.result(success)
        if (!success || reason == CredentialReason.OPEN) return
        save(requireNotNull(previous.options).copy(locked = reason == CredentialReason.ENABLE))
    }

    fun updateDisplay(hideRecents: Boolean? = null, hideToday: Boolean? = null) {
        val previous = mutable.value
        val current = previous.options ?: return
        if (!previous.canEnter || previous.busy) return
        val next = current.copy(
            hideRecents = hideRecents ?: current.hideRecents,
            hideToday = hideToday ?: current.hideToday,
        )
        if (current == next) return
        mutable.value = previous.copy(saving = true, error = null)
        save(next)
    }

    private fun save(next: AppPrivacyOptions) {
        val previous = mutable.value.options
        viewModelScope.launch {
            val actual = withContext(Dispatchers.IO + NonCancellable) {
                try {
                    AppPrivacyPreferences.write(context, next, previous)
                } catch (_: Exception) {
                    // 即使写入中途失败，也只按当前可读取的持久化状态决定是否允许访问。
                }
                val stored = readOptions()
                if (stored == null || previous?.locked != stored.locked) {
                    try {
                        TodayWidget.refreshNow(context)
                    } catch (_: RuntimeException) {
                        // 宿主不可用时保留已写入的保护，交由下次刷新重试。
                        TodayWidget.refresh(context)
                    }
                }
                stored
            }
            mutable.value = mutable.value.saved(actual, failed = actual != next)
        }
    }
}
