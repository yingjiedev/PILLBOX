package com.pillbox.app.settings

import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pillbox.app.R
import com.pillbox.app.reminder.ReminderNotifier
import com.pillbox.app.update.AppUpdateSettings
import com.pillbox.core.data.storage.DataResetFailedException
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.privacy.ReminderNotificationText
import com.pillbox.core.model.store.DataOwner
import com.pillbox.core.model.store.PrivacySettingsStore
import com.pillbox.core.model.store.StorageState
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页：隐私默认、清除数据与应用更新。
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
            .padding(horizontal = 12.dp, vertical = 16.dp),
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

        AppUpdateSettings()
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
    if (settings == null) {
        CircularProgressIndicator(Modifier.padding(16.dp))
        Text("正在读取设置")
        return
    }
    val detailed = settings.showReminderDetailsOnLockScreen
    // 只用固定示例，不从用户药板提取预览内容。
    val preview = ReminderNotificationText.of(settings, LocalDate.of(2026, 12, 27), 14, PillKind.ACTIVE)
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)) {
        Image(
            painterResource(R.drawable.lock_preview), null, Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(20.dp), tint = PillboxColor.Accent)
                Text("锁屏预览（示例）", style = MaterialTheme.typography.titleMedium)
            }
            Row(
                Modifier.fillMaxWidth()
                    .background(Color.White.copy(alpha = .75f), MaterialTheme.shapes.large)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Notifications, null, Modifier.size(30.dp), tint = PillboxColor.Period)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(preview.title, style = MaterialTheme.typography.titleMedium)
                    Text(preview.body.replace(" · ", "\n"), color = PillboxColor.OnSurfaceVariant)
                }
            }
        }
    }
    PillboxCard {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val stack = LocalDensity.current.fontScale > 1.3f
            val choice: @Composable (Boolean, Modifier) -> Unit = { detail, modifier ->
                val selected = detailed == detail
                Row(
                    modifier.clip(CircleShape)
                        .background(if (selected) PillboxColor.Accent else PillboxColor.Outline)
                        .selectable(selected, enabled = !busy, role = Role.RadioButton) {
                            if (!selected) onChange(detail)
                        }.heightIn(min = 48.dp).padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (detail) "详细提醒" else "通用提醒", style = MaterialTheme.typography.titleMedium,
                        color = if (selected) Color.White else PillboxColor.OnSurfaceVariant)
                    if (selected) Icon(Icons.Outlined.Check, null, Modifier.padding(start = 6.dp), tint = Color.White)
                }
            }
            if (stack) {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    choice(false, Modifier.fillMaxWidth())
                    choice(true, Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.background(PillboxColor.Outline, CircleShape).selectableGroup()) {
                    choice(false, Modifier.weight(1f))
                    choice(true, Modifier.weight(1f))
                }
            }
            Text(
                if (busy) "正在保存…" else "选中后立即生效。详细提醒会在锁屏显示服药日期和药片信息。",
                Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DataCard(
    busy: Boolean,
    onClearRequested: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    PillboxCard {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Shield, null, Modifier.size(30.dp), tint = PillboxColor.Focus)
            Column(Modifier.weight(1f)) {
                Text("本机数据", style = MaterialTheme.typography.titleMedium)
                Text(if (expanded) "服药、出血、症状与专注记录只保存在本机，不参与云备份与设备迁移。" else "仅保存在本机",
                    color = PillboxColor.OnSurfaceVariant)
            }
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ChevronRight,
                if (expanded) "收起说明" else "查看存储说明")
        }
    }
    PillboxCard {
        TextButton(
            modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp),
            enabled = !busy,
            onClick = onClearRequested,
        ) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text("清除本机数据", modifier = Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.error)
        }
    }
}
