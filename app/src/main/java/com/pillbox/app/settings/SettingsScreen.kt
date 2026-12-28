package com.pillbox.app.settings

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.core.data.storage.DataResetFailedException
import com.pillbox.app.reminder.ReminderNotifier
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.privacy.ReminderNotificationText
import java.time.LocalDate
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.store.DataOwner
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.model.store.PrivacySettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * 设置页：隐私默认与清除数据。
 *
 * 清除前必须二次确认；确认后由 [DataOwner] 先取消通知、再单事务清空记录，
 * 最后回调各模块复位摘要。清除失败时保留原数据并提示重试。
 */
@Composable
fun SettingsScreen(
    privacySettings: PrivacySettingsStore,
    dataOwner: DataOwner,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    focusStorageState: FocusStorageState = FocusStorageState.SAVED,
    pillStorageState: StorageState = StorageState.SAVED,
    periodStorageState: StorageState = StorageState.SAVED,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var settings by remember { mutableStateOf<PrivacySettings?>(null) }
    var showClearDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var cleared by remember { mutableStateOf(false) }

    LaunchedEffect(privacySettings) {
        settings = try {
            withContext(Dispatchers.IO) { privacySettings.settings() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "读取隐私设置失败")
            PrivacySettings()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
            }
            Text("设置", style = MaterialTheme.typography.headlineLarge)
        }

        PrivacyCard(
            settings = settings,
            busy = busy,
            onChange = { enabled ->
                if (busy) return@PrivacyCard
                val previous = settings ?: return@PrivacyCard
                val updated = previous.copy(showReminderDetailsOnLockScreen = enabled)
                busy = true
                settings = updated
                cleared = false
                message = null
                scope.launch {
                    try {
                        // 离开页面也要完成本次保存和通知撤回，避免仍显示旧详情。
                        val hidden = withContext(NonCancellable + Dispatchers.IO) {
                            privacySettings.upsertSettings(updated)
                            enabled || runCatching { ReminderNotifier.hidePostedDetails(context) }.isSuccess
                        }
                        if (!hidden) message = "已关闭详细内容，请手动清除通知栏中的旧提醒。"
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "隐私设置保存失败")
                        settings = previous
                        message = "设置保存失败，请重试。"
                    } finally {
                        busy = false
                    }
                }
            },
        )

        DataCard(
            busy = busy,
            onClearRequested = { showClearDialog = true },
        )

        val clearMessage = when {
            !cleared -> null
            focusStorageState == FocusStorageState.SAVED && pillStorageState == StorageState.SAVED &&
                periodStorageState == StorageState.SAVED -> "已清除本机数据。"
            focusStorageState == FocusStorageState.PENDING || pillStorageState == StorageState.PENDING ||
                periodStorageState == StorageState.PENDING -> "正在清除本机记录…"
            else -> null // 失败时显示对应模块的重试入口。
        }
        (message ?: clearMessage)?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { if (!busy) showClearDialog = false },
            title = { Text("清除本机数据？") },
            text = {
                Text(
                    "药板、服药记录、出血与症状记录、专注会话和提醒设置都会被删除，" +
                        "且无法恢复。",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            cleared = false
                            message = null
                            // 清除是短事务：用户中途离开页面时也要跑完，避免半清状态。
                            val outcome = try {
                                withContext(NonCancellable) { dataOwner.clearAll() }
                                ClearOutcome.CLEARED
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: DataResetFailedException) {
                                Log.e(TAG, "数据已清除，但模块摘要复位失败")
                                ClearOutcome.RESET_FAILED
                            } catch (e: Exception) {
                                Log.e(TAG, "清除本机数据失败")
                                ClearOutcome.FAILED
                            }
                            busy = false
                            showClearDialog = false
                            when (outcome) {
                                ClearOutcome.CLEARED -> {
                                    settings = PrivacySettings()
                                    cleared = true
                                }

                                ClearOutcome.RESET_FAILED -> {
                                    settings = PrivacySettings()
                                    message = "数据已清除，但页面摘要复位失败，请重试或重启应用。"
                                }

                                ClearOutcome.FAILED -> {
                                    message = "清除失败，请重试。"
                                }
                            }
                        }
                    },
                ) {
                    Text(if (busy) "正在清除" else "清除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { showClearDialog = false },
                ) {
                    Text("取消")
                }
            },
        )
    }
}

/** 清除结果：成功、已清除但复位失败、数据未动。 */
private enum class ClearOutcome {
    CLEARED,
    RESET_FAILED,
    FAILED,
}

private const val TAG = "PillboxSettings"

/** 隐私默认：锁屏通知是否展示详细内容。 */
@Composable
private fun PrivacyCard(
    settings: PrivacySettings?,
    busy: Boolean,
    onChange: (Boolean) -> Unit,
) {
    PillboxCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "提醒隐私",
                style = MaterialTheme.typography.titleMedium,
                color = PillboxColor.OnSurface,
            )

            if (settings == null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                    Text(
                        text = "正在读取设置",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            } else {
                val enabled = settings.showReminderDetailsOnLockScreen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(
                            value = enabled,
                            enabled = !busy,
                            role = Role.Switch,
                            onValueChange = onChange,
                        )
                        .semantics(mergeDescendants = true) {}
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "锁屏通知显示详细内容",
                            style = MaterialTheme.typography.bodyLarge,
                            color = PillboxColor.OnSurface,
                        )
                        Text(
                            text = "开启后显示日期、粒序和药片类型。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PillboxColor.OnSurfaceVariant,
                        )
                    }
                    Switch(checked = enabled, onCheckedChange = null)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().background(PillboxColor.Outline, MaterialTheme.shapes.medium)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Notifications, contentDescription = null, tint = PillboxColor.Period)
                    // 仅用固定示例，预览不读取用户的药板或服药记录。
                    val preview = ReminderNotificationText.of(settings, LocalDate.of(2026, 12, 27), 14, PillKind.ACTIVE)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("通知示例", style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
                        Text(preview.title, style = MaterialTheme.typography.titleMedium)
                        Text(preview.body, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 本机数据：说明备份策略与清除入口。 */
@Composable
private fun DataCard(
    busy: Boolean,
    onClearRequested: () -> Unit,
) {
    PillboxCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.Shield, contentDescription = null, tint = PillboxColor.Focus)
                Text("本机数据", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = "服药、出血、症状与专注记录只保存在本机，" +
                    "不参与云备份与设备迁移。",
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
        }
    }
    PillboxCard {
        TextButton(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            enabled = !busy,
            onClick = onClearRequested,
        ) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text("清除本机数据", modifier = Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.error)
        }
    }
}
