package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pillbox.core.designsystem.component.LightButtonStyle
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxLightButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillSlot

/** 历史详情先核对计划归属，再进入与当前板共用的实际时间编辑器。 */
@Composable
internal fun HistoricalPillDialog(
    slot: PillSlot,
    boardLabel: String,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    recordDetails: @Composable () -> Unit,
) {
    val taken = slot.log != null
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(24.dp), color = PillboxColor.Surface) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
                val stacked = maxWidth < with(LocalDensity.current) { 16.sp.toDp() * 13 + 48.dp }
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val title: @Composable () -> Unit = {
                            Text("服药记录", Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                        val status: @Composable () -> Unit = {
                            Row(
                                Modifier.semantics(mergeDescendants = true) {},
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val color = if (taken) PillboxColor.Recorded else PillboxColor.OnSurfaceMuted
                                val icon = when {
                                    taken -> Icons.Outlined.CheckCircle
                                    slot.notTaken -> Icons.Outlined.RemoveCircleOutline
                                    else -> Icons.Outlined.RadioButtonUnchecked
                                }
                                Icon(icon, null, Modifier.size(18.dp), tint = color)
                                Text(slot.status(slot.date), color = color)
                            }
                        }
                        RecordPair(stacked, title, status)
                        Column(
                            Modifier.fillMaxWidth().background(Color(0xFFFAF5F6), RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val date = slot.date
                            RecordFact(stacked, Icons.Outlined.CalendarToday, "计划日期",
                                "${date.year}年${date.monthValue}月${date.dayOfMonth}日")
                            HorizontalDivider(color = PillboxColor.Divider)
                            RecordFact(stacked, Icons.Outlined.GridView, boardLabel, "第 ${slot.index} 粒 · ${slot.kind.label}")
                        }
                        recordDetails()
                    }
                    val label = if (taken) "更正时间" else "补记服药"
                    if (stacked) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PillboxButton(label, onEdit, Modifier.fillMaxWidth())
                            PillboxLightButton("关闭", onClose, LightButtonStyle.Card, Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillboxLightButton("关闭", onClose, LightButtonStyle.Card, Modifier.weight(1f))
                            PillboxButton(label, onEdit, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordFact(stacked: Boolean, icon: ImageVector, label: String, value: String) {
    RecordPair(
        stacked,
        leading = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, null, Modifier.size(18.dp), tint = PillboxColor.OnSurfaceVariant)
                Text(label, color = PillboxColor.OnSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        },
        trailing = { Text(value, color = PillboxColor.OnSurface, style = MaterialTheme.typography.bodyMedium) },
        modifier = Modifier.semantics(mergeDescendants = true) {},
    )
}

@Composable
private fun RecordPair(
    stacked: Boolean,
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (stacked) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            leading()
            trailing()
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            leading()
            trailing()
        }
    }
}
