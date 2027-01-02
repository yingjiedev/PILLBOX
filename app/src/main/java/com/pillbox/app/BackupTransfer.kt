package com.pillbox.app

import android.net.Uri
import com.pillbox.app.widget.TodayWidget
import com.pillbox.core.data.backup.BackupCodec
import com.pillbox.core.data.backup.BackupFile
import com.pillbox.core.data.backup.BackupPreview
import com.pillbox.core.data.backup.BackupRestoreException
import com.pillbox.core.data.backup.BackupRestoreFailure
import com.pillbox.core.data.backup.BackupSnapshot
import com.pillbox.core.data.backup.previewBackup
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.store.StorageState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException

/** 只在本次核对期间保留两份快照，不把正文和口令写入 SavedState 或临时文件。 */
internal class RestoreDraft(
    val local: BackupSnapshot,
    val incoming: BackupSnapshot,
    val preview: BackupPreview,
)

internal class BackupTransfer(private val app: PillboxApplication) {
    private val storage get() = app.storage.backups
    private fun cards() = app.getSharedPreferences("today_cards", 0).all["visible"] as? String

    private suspend fun snapshot(): BackupSnapshot {
        app.pillboxStore.awaitPendingWrites()
        app.periodStore.awaitPendingWrites()
        app.focusStore.awaitPendingWrites()
        check(app.pillboxStore.storageState.value == StorageState.SAVED &&
            app.periodStore.storageState.value == StorageState.SAVED &&
            app.focusStore.storageState.value == FocusStorageState.SAVED)
        return storage.snapshot(cards())
    }

    suspend fun export(uri: Uri, password: CharArray) = withContext(Dispatchers.IO) {
        val payload = BackupCodec.encode(snapshot())
        val file = try {
            BackupFile.encrypt(payload, password)
        } finally {
            password.fill('\u0000')
            payload.fill(0)
        }
        check(uri.scheme == "content")
        val stream = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        stream.use { it.write(file) }
    }

    suspend fun inspect(uri: Uri, password: CharArray): RestoreDraft = withContext(Dispatchers.IO) {
        check(uri.scheme == "content")
        val stream = app.contentResolver.openInputStream(uri) ?: throw IOException()
        val payload = try {
            stream.use { BackupFile.decrypt(it, password) }
        } finally {
            password.fill('\u0000')
        }
        val incoming = try {
            BackupCodec.decode(payload)
        } finally {
            payload.fill(0)
        }
        val local = snapshot()
        RestoreDraft(local, incoming, previewBackup(local, incoming))
    }

    /** 事务提交后必须完成内存重载和重新排期，即使发起恢复的页面已销毁。 */
    suspend fun restore(draft: RestoreDraft, chosen: Set<String>): Boolean =
        withContext(Dispatchers.IO + NonCancellable) {
            var saved: BackupSnapshot? = null
            app.reminderCoordinator.whileClearingData {
                if (app.focusStore.sessions.value.any { it.status == FocusStatus.RUNNING }) {
                    throw BackupRestoreException(BackupRestoreFailure.FOCUS_RUNNING)
                }
                saved = app.pillboxStore.duringRestore {
                    app.periodStore.duringRestore {
                        app.focusStore.duringRestore {
                            app.focusTags.duringReplacement {
                                storage.restore(draft.local, draft.incoming, chosen, cards())
                            }
                        }
                    }
                }
            }
            val layout = checkNotNull(saved).cards
            val layoutSaved = layout == null || layout == draft.local.cards ||
                TodayCardPreferences(app).save(decodeCards(layout))
            TodayWidget.refresh(app)
            app.refillScheduler.refresh()
            layoutSaved
        }
}
