package com.pillbox.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.store.StorageState

/** 固定在滚动区外，让历史列表底部的更正或删除失败也能立即看到。 */
@Composable
internal fun FocusStorageNotice(state: FocusStorageState, onRetry: () -> Unit) {
    val message = when (state) {
        FocusStorageState.SAVED -> return
        FocusStorageState.LOADING -> "正在读取专注记录…"
        FocusStorageState.LOAD_FAILED -> "无法读取专注记录，请重试后再开始。"
        FocusStorageState.PENDING -> "正在保存专注变更…"
        FocusStorageState.SAVE_FAILED -> "专注变更尚未保存，退出后可能丢失。"
        FocusStorageState.DELETE_FAILED -> "专注记录删除失败，重开后可能再次出现。"
        FocusStorageState.CLEAR_FAILED -> "专注记录未能完全清除，请重试。"
    }
    val failed = state != FocusStorageState.LOADING && state != FocusStorageState.PENDING
    StorageNotice(message, failed, "重试", onRetry)
}

@Composable
internal fun HealthStorageNotice(module: String, state: StorageState, onRetry: () -> Unit) {
    val message = when (state) {
        StorageState.SAVED -> return
        StorageState.LOADING -> "正在读取${module}记录…"
        StorageState.LOAD_FAILED -> "无法读取${module}记录，请重试。"
        StorageState.PENDING -> "正在保存${module}变更…"
        StorageState.SAVE_FAILED -> "${module}变更尚未保存，退出后可能丢失。"
        StorageState.CLEAR_FAILED -> "${module}记录未能完全清除，请重试。"
    }
    val failed = state != StorageState.LOADING && state != StorageState.PENDING
    StorageNotice(message, failed, "重试$module", onRetry)
}

@Composable
private fun StorageNotice(message: String, failed: Boolean, action: String, onRetry: () -> Unit) {
    Surface(
        color = if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (failed) {
                TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) }
            }
        }
    }
}
