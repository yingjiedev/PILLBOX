package com.pillbox.app.settings

import android.util.Log
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pillbox.app.BuildConfig
import com.pillbox.app.R
import com.pillbox.app.reminder.ReminderNotifier
import com.pillbox.core.data.storage.DataResetFailedException
import com.pillbox.core.data.db.ClearCounts
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.privacy.ReminderNotificationText
import com.pillbox.core.model.store.DataOwner
import com.pillbox.core.model.store.PrivacySettingsStore
import com.pillbox.core.model.store.DataClearScope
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
    onCheckUpdates: (() -> Unit)? = null,
    awaitClear: suspend (DataClearScope) -> Boolean = { true },
    loadClearCounts: (suspend () -> ClearCounts)? = null,
    onOrganizeCards: (() -> Unit)? = null,
    onPrivacy: (() -> Unit)? = null,
    onBackup: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var settings by remember { mutableStateOf<PrivacySettings?>(null) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    val settingsScroll = rememberScrollState()
    var showClearDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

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

    if (showClearDialog) {
        var counts by remember { mutableStateOf<ClearCounts?>(null) }
        LaunchedEffect(Unit) {
            counts = try {
                loadClearCounts?.invoke()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // 计数不可用时仍逐项列明清除与保留范围。
            }
        }
        ClearDataScreen(
            onBack = { showClearDialog = false },
            summary = { target ->
                counts?.let {
                    when (target) {
                        DataClearScope.MEDBOX -> "${it.boards} 板药 · ${it.medication} 条服药记录"
                        DataClearScope.PERIOD -> "${it.periods} 段出血 · ${it.symptomDays} 天症状 · ${it.notes} 条备注"
                        DataClearScope.FOCUS -> "${it.sessions} 段专注"
                        DataClearScope.ALL -> null
                    }
                }
            },
            onClear = { target ->
                try {
                    dataOwner.clear(target)
                } catch (failure: DataResetFailedException) {
                    if (target == DataClearScope.ALL) settings = PrivacySettings()
                    throw failure
                }
                if (target == DataClearScope.ALL) settings = PrivacySettings()
                message = null
                if (awaitClear(target)) ClearResult.CLEARED else ClearResult.RESET_FAILED
            },
        )
        return
    }

    BackHandler(enabled = showAbout) { showAbout = false }
    val title = if (showAbout) "关于有时" else "设置"
    Column(
        modifier = modifier
            .fillMaxSize()
            .semantics { paneTitle = title }
            .verticalScroll(if (showAbout) rememberScrollState() else settingsScroll)
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                modifier = Modifier.size(48.dp),
                onClick = { if (showAbout) showAbout = false else onBack() },
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
            }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        }

        if (showAbout) {
            AboutContent(
                onCheckUpdates = onCheckUpdates,
                busy = busy,
                onClearRequested = { showClearDialog = true },
            )
        } else {
            PrivacyCard(
                settings = settings,
                busy = busy,
                onChange = { enabled ->
                    if (busy) return@PrivacyCard
                    val previous = settings ?: return@PrivacyCard
                    val updated = previous.copy(showReminderDetailsOnLockScreen = enabled)
                    busy = true
                    settings = updated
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
            if (onPrivacy != null) {
                SettingsRow(
                    icon = EntrySymbol.Privacy,
                    title = "应用锁与私密显示",
                    summary = "系统验证、最近任务预览和今日页详情",
                    modifier = Modifier.testTag("privacy-settings"),
                    onClick = onPrivacy,
                )
            }
            if (onOrganizeCards != null) {
                SettingsRow(
                    icon = EntrySymbol.Cards,
                    title = "整理今日卡片",
                    summary = "调整显示顺序，隐藏不常用的卡片",
                    modifier = Modifier.testTag("today-card-settings"),
                    onClick = onOrganizeCards,
                )
            }
            if (onBackup != null) {
                SettingsRow(
                    icon = EntrySymbol.Backup,
                    title = "备份与恢复",
                    summary = "保存加密文件，或从已有文件恢复记录",
                    modifier = Modifier.testTag("backup-settings"),
                    onClick = onBackup,
                )
            }
            SettingsRow(
                icon = EntrySymbol.About,
                title = "关于有时",
                summary = "应用更新与本机数据",
                onClick = { showAbout = true },
            )
        }

        message?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

}

private const val TAG = "PillboxSettings"

@Composable
private fun LockScreenPreview(settings: PrivacySettings) {
    // 只用固定示例，不从用户药板提取预览内容。
    val preview = ReminderNotificationText.of(settings, LocalDate.of(2026, 12, 27), 14, PillKind.ACTIVE)
    Box(Modifier.fillMaxWidth()) {
        Image(
            painterResource(R.drawable.lock_preview), null, Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        Column(
            Modifier.fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        .65f to PillboxColor.Surface.copy(alpha = 0f),
                        1f to PillboxColor.Surface,
                    ),
                )
                .padding(16.dp),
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
}

/** 隐私默认：锁屏通知是否展示详细内容。 */
@Composable
private fun PrivacyCard(
    settings: PrivacySettings?,
    busy: Boolean,
    onChange: (Boolean) -> Unit,
) {
    PillboxCard {
        if (settings == null) {
            CircularProgressIndicator(Modifier.padding(16.dp))
            Text("正在读取设置", Modifier.padding(start = 16.dp, bottom = 16.dp))
            return@PillboxCard
        }
        val detailed = settings.showReminderDetailsOnLockScreen
        LockScreenPreview(settings)
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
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
private fun AboutContent(
    onCheckUpdates: (() -> Unit)?,
    busy: Boolean,
    onClearRequested: () -> Unit,
) {
    SettingsRow(
        icon = EntrySymbol.Update,
        title = "应用更新",
        summary = if (onCheckUpdates == null) {
            "${BuildConfig.VERSION_NAME} · 通过开发工具更新"
        } else {
            "当前版本 ${BuildConfig.VERSION_NAME}"
        },
        actionLabel = "检查更新",
        onClick = onCheckUpdates,
    )
    SettingsRow(
        icon = EntrySymbol.Privacy,
        title = "本机数据",
        summary = "记录保存在本机，不参与云备份与设备迁移。你可以在设置里手动导出加密备份。",
    )
    PillboxCard {
        TextButton(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            enabled = !busy,
            onClick = onClearRequested,
        ) {
            Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
            Text("清除本机数据", Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun SettingsRow(
    icon: EntrySymbol,
    title: String,
    summary: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val stack = LocalDensity.current.fontScale > 1.3f
    val action = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    PillboxCard {
        Row(
            modifier.fillMaxWidth().then(action).heightIn(min = 72.dp).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PillboxEntryIcon(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
                if (onClick != null && actionLabel != null && stack) {
                    Text(actionLabel, color = PillboxColor.Accent, style = MaterialTheme.typography.labelLarge)
                }
            }
            if (onClick != null && (actionLabel == null || !stack)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (actionLabel != null) Text(actionLabel, color = PillboxColor.Accent, style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.Outlined.ChevronRight, null, tint = PillboxColor.OnSurfaceMuted)
                }
            }
        }
    }
}
