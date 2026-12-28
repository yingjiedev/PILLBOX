package com.pillbox.feature.today

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusPreset
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun FirstDay(
    today: LocalDate,
    onSettings: () -> Unit,
    onQuick: () -> Unit,
    onCreate: () -> Unit,
    onPeriod: () -> Unit,
    onFocus: () -> Unit,
) {
    PillboxPageHeader("今日", Modifier.padding(start = 8.dp)) {
        Row {
            IconButton(onSettings) { Icon(Icons.Outlined.Settings, "设置") }
            IconButton(onQuick) { Icon(Icons.Outlined.Add, "快速记录") }
        }
    }
    val showButterfly = LocalDensity.current.fontScale <= 1.25f
    Box(Modifier.fillMaxWidth().heightIn(min = if (showButterfly) 184.dp else 0.dp)) {
        if (showButterfly) {
            Image(
                painterResource(R.drawable.first_day_butterfly), null,
                Modifier.align(Alignment.BottomEnd).width(228.dp),
            )
        }
        Text(
            today.format(DateTimeFormatter.ofPattern("M月d日  E", Locale.CHINA)),
            Modifier.padding(start = 8.dp), style = MaterialTheme.typography.headlineLarge,
        )
    }
    PillboxCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            TaskRow(Icons.Outlined.MedicalServices, "药盒", "优思悦 · 28 粒", onCreate) {
                Text("创建药板", Modifier.background(PillboxColor.Action, CircleShape).padding(16.dp, 10.dp),
                    style = MaterialTheme.typography.titleMedium, color = PillboxColor.OnAction)
            }
            HorizontalDivider(color = PillboxColor.Divider)
            TaskRow(Icons.Outlined.WaterDrop, "经期", "暂无记录", onPeriod) {
                Text("记录出血", color = PillboxColor.Accent)
                Icon(Icons.Outlined.ChevronRight, null, tint = PillboxColor.Accent)
            }
            HorizontalDivider(color = PillboxColor.Divider)
            TaskRow(Icons.Outlined.Timer, "专注", "今日 0 分钟", onFocus) {
                Icon(Icons.Outlined.PlayArrow, null, tint = PillboxColor.Accent)
                Text("开始 ${FocusPreset.QUICK_START_SECONDS / 60} 分钟", color = PillboxColor.Accent)
            }
        }
    }
}

@Composable
private fun TaskRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    action: @Composable () -> Unit,
) {
    val stacked = LocalDensity.current.fontScale > 1.25f
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp)) {
        Row(Modifier.heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(30.dp), tint = PillboxColor.Accent)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
            }
            if (!stacked) Row(verticalAlignment = Alignment.CenterVertically) { action() }
        }
        if (stacked) Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) { action() }
    }
}
