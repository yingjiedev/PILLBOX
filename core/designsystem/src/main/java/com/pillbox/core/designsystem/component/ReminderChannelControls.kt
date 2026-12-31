package com.pillbox.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import kotlinx.coroutines.delay

fun reminderChannelLabel(sound: Boolean, vibration: Boolean): String = when {
    sound && vibration -> "响铃和振动"
    sound -> "仅响铃"
    vibration -> "仅振动"
    else -> "静默通知"
}

@Composable
fun ReminderChannelControls(channelLabel: String, onOpenSound: () -> Unit, onTest: () -> Boolean) {
    FlowRow(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "打开系统通知设置", onClick = onOpenSound),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("铃声与振动", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(channelLabel, color = PillboxColor.JournalAction)
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = PillboxColor.JournalAction)
        }
    }
    var result by remember(channelLabel) { mutableStateOf<String?>(null) }
    LaunchedEffect(result) {
        if (result != null) {
            delay(4_000)
            result = null
        }
    }
    ReminderActionButton("试发提醒", enabled = result == null) {
        result = if (onTest()) "已试发，请查收" else "试发失败，请重试"
    }
    Text(
        result ?: "受音量和勿扰影响",
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = PillboxColor.OnSurfaceMuted,
    )
}

@Composable
fun ReminderActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = PillboxColor.JournalAction),
    ) { Text(label) }
}
