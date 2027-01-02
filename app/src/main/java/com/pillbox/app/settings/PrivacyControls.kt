package com.pillbox.app.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pillbox.app.R
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxEntryIcon
import com.pillbox.core.designsystem.theme.PillboxColor

/** 开关和示例只反映已生效的设置。验证及写入由调用方完成，失败时不提前改变显示。 */
@Composable
internal fun PrivacyControls(
    locked: Boolean,
    hideRecents: Boolean,
    hideToday: Boolean,
    canLock: Boolean,
    busy: Boolean,
    error: String?,
    onLock: (Boolean) -> Unit,
    onRecents: (Boolean) -> Unit,
    onToday: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val title = "应用锁与私密显示"
    BackHandler { if (!busy) onBack() }
    Column(
        Modifier.fillMaxSize().testTag("privacy-controls").semantics { paneTitle = title }
            .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !busy, modifier = Modifier.size(48.dp).testTag("privacy-back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回")
            }
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
            if (busy) {
                CircularProgressIndicator(
                    Modifier.size(24.dp).semantics { contentDescription = "正在处理隐私设置" },
                    strokeWidth = 2.dp,
                )
            }
        }
        PillboxCard {
            PrivacySwitchRow(
                tag = "privacy-lock",
                icon = Icons.Outlined.Fingerprint,
                tint = PillboxColor.EntryTeal,
                title = "应用锁",
                summary = when {
                    !canLock && locked -> "应用锁仍开启。请先设置设备锁屏密码，再返回验证。"
                    !canLock -> "请先设置设备锁屏密码，再返回这里开启应用锁。"
                    locked -> "打开应用时需要系统验证"
                    else -> "直接进入应用，无需验证"
                },
                checked = locked,
                enabled = canLock && !busy,
                onChange = onLock,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PillboxColor.Divider)
            PrivacySwitchRow(
                tag = "privacy-recents",
                icon = Icons.Outlined.Layers,
                tint = PillboxColor.EntryViolet,
                title = "隐藏最近任务预览",
                summary = when {
                    locked -> "应用锁已遮住页面，关锁后恢复原设置"
                    hideRecents -> "切换应用时遮住页面内容"
                    else -> "切换应用时可见上次页面"
                },
                checked = locked || hideRecents,
                enabled = !locked && !busy,
                onChange = onRecents,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PillboxColor.Divider)
            PrivacySwitchRow(
                tag = "privacy-today",
                icon = Icons.Outlined.VisibilityOff,
                tint = PillboxColor.EntryCoral,
                title = "隐藏今日页详情",
                summary = if (hideToday) "仅显示卡片名称" else "显示服药、经期等记录",
                checked = hideToday,
                enabled = !busy,
                onChange = onToday,
            )
        }
        if (!error.isNullOrBlank()) {
            Text(
                error, Modifier.padding(horizontal = 6.dp).testTag("privacy-error")
                    .semantics { liveRegion = LiveRegionMode.Assertive },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            )
        }
        PrivacyExamples(locked || hideRecents, hideToday)
        Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "开启应用锁后，桌面小组件也会隐藏状态。锁屏通知的内容仍由提醒设置决定。",
                style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted,
            )
            Text(
                "开启和关闭应用锁都需要系统验证。可用手机锁屏密码验证。验证取消或失败，应用锁保持原状态。",
                Modifier.testTag("privacy-recovery"),
                style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted,
            )
        }
    }
}

@Composable
private fun PrivacySwitchRow(
    tag: String,
    icon: ImageVector,
    tint: Color,
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val stack = LocalDensity.current.fontScale > 1.3f
    Column(
        Modifier.fillMaxWidth().testTag(tag)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, null, Modifier.size(30.dp).background(tint, CircleShape).padding(5.dp), tint = Color.White)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (!stack) Text(summary, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
            }
            Switch(checked = checked, enabled = enabled, onCheckedChange = null)
        }
        if (stack) Text(summary, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
    }
}

/** 用同一份固定的今日页示例说明两个开关的组合效果，不读取任何个人记录。 */
@Composable
private fun PrivacyExamples(hideRecents: Boolean, hideToday: Boolean) {
    PillboxCard {
        Box(Modifier.fillMaxWidth()) {
            Image(
                painterResource(R.drawable.lock_preview), null, Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .28f), Color.White.copy(alpha = .78f))))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("显示效果示例", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (LocalDensity.current.fontScale > 1.25f || maxWidth < 276.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrivacySample("最近任务", hideRecents, hideToday, Modifier.fillMaxWidth().testTag("privacy-preview-recents"))
                            PrivacySample("今日页", false, hideToday, Modifier.fillMaxWidth().testTag("privacy-preview-today"))
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrivacySample("最近任务", hideRecents, hideToday, Modifier.weight(1f).testTag("privacy-preview-recents"))
                            PrivacySample("今日页", false, hideToday, Modifier.weight(1f).testTag("privacy-preview-today"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacySample(title: String, covered: Boolean, hideToday: Boolean, modifier: Modifier) {
    Column(
        modifier.semantics(mergeDescendants = true) {}
            .background(Color.White.copy(alpha = .9f), MaterialTheme.shapes.medium)
            .heightIn(min = 116.dp).padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        if (covered) {
            Icon(Icons.Outlined.VisibilityOff, null, Modifier.size(32.dp), tint = PillboxColor.Accent)
            Text("内容已隐藏", style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
        } else {
            for (symbol in listOf(EntrySymbol.Medbox, EntrySymbol.Period)) {
                val pill = symbol == EntrySymbol.Medbox
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PillboxEntryIcon(symbol)
                    if (hideToday) {
                        Text(if (pill) "药盒" else "经期", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(
                            if (pill) "已服用" else "出血第 2 天", style = MaterialTheme.typography.bodySmall,
                            color = if (pill) PillboxColor.Recorded else PillboxColor.Period,
                        )
                    }
                }
            }
        }
    }
}
