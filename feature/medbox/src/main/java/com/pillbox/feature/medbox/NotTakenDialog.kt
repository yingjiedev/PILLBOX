package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillSlot
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun NotTakenDialog(
    slot: PillSlot,
    today: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = PillboxColor.BackgroundTop) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Outlined.Remove, contentDescription = null, tint = PillboxColor.Accent,
                    modifier = Modifier.size(40.dp).background(PillboxColor.JournalSelection, CircleShape).padding(6.dp),
                )
                Text(
                    "这一天未服用？", Modifier.padding(top = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
                Text(
                    "${slot.date.recordLabel(today)} · 第 ${slot.index} 粒", Modifier.padding(top = 4.dp),
                    textAlign = TextAlign.Center, color = PillboxColor.OnSurfaceVariant,
                )
                val original = slot.log?.actualTime()?.format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"))
                Text(
                    if (original == null) "当前为「未记录」。\n仅停止这一天的提醒，之后可以撤销。"
                    else "当前为「已服用」（$original）。\n原服用时间将被移除。撤销后回到「未记录」。",
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp),
                    style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
                )
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth < with(LocalDensity.current) { 16.sp.toDp() * 10 + 40.dp }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DecisionButton(false, onDismiss, Modifier.fillMaxWidth())
                            DecisionButton(true, onConfirm, Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DecisionButton(false, onDismiss, Modifier.weight(1f))
                            DecisionButton(true, onConfirm, Modifier.weight(1.1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DecisionButton(confirm: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick = onClick, modifier = modifier.heightIn(min = 48.dp), shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (confirm) PillboxColor.Accent else PillboxColor.AccentContainer,
            contentColor = if (confirm) PillboxColor.OnAccent else PillboxColor.Accent,
        ),
    ) {
        Text(if (confirm) "确认未服用" else "取消", style = MaterialTheme.typography.labelLarge)
    }
}
