package com.pillbox.feature.period

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingAmountPreview

/** 同一天只展示一组选择，多段区间不重复生成入口。 */
@Composable
internal fun BleedingAmountPicker(amount: BleedingAmount?, onSelect: (BleedingAmount?) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("amount-section")) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("出血量", Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.bodyLarge, color = PillboxColor.JournalInk)
            if (amount == null) {
                Text("未填写", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
            } else {
                TextButton(
                    onClick = { onSelect(null) },
                    modifier = Modifier.testTag("amount-clear").heightIn(min = 48.dp).widthIn(min = 48.dp)
                        .semantics { contentDescription = "清空当天出血量" },
                ) {
                    Text("清空", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val minimum = with(LocalDensity.current) { maxOf(48.dp, 16.sp.toDp() * 2 + 16.dp) }
            val columns = when {
                maxWidth >= minimum * 4 + 24.dp -> 4
                maxWidth >= minimum * 2 + 8.dp -> 2
                else -> 1
            }
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BleedingAmount.entries.chunked(columns).forEach { options ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { option ->
                            val selected = amount == option
                            Box(
                                Modifier.weight(1f).testTag("amount-${option.name}")
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) PillboxColor.JournalRose else Color.White.copy(.86f))
                                    .selectable(selected, role = Role.RadioButton) { if (!selected) onSelect(option) }
                                    .semantics { contentDescription = "出血量，${option.label}" }
                                    .heightIn(min = 48.dp).padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    option.label, style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) PillboxColor.OnAccent else PillboxColor.OnSurfaceVariant,
                                    textDecoration = if (selected) TextDecoration.Underline else null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 日期清单和操作放在同一个滚动区，放大字号后仍可读完清单再做决定。 */
@Composable
internal fun BleedingAmountDialog(
    preview: BleedingAmountPreview,
    onDismiss: () -> Unit,
    onConfirm: (removeUncovered: Boolean) -> Boolean,
) {
    var failed by remember(preview) { mutableStateOf(false) }
    val deleting = preview.replacement == null
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = PillboxColor.Surface) {
            Column(
                Modifier.fillMaxWidth().testTag("amount-confirm").verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (deleting) "删除这段出血记录？" else "更改这段出血记录？",
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    (if (deleting) "删除后" else "更改后") +
                        "，以下日期将不再属于任何出血区间。你可以保留原日期上的出血量，也可以清除这些出血量。",
                    style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    preview.uncovered.forEach { (date, amount) ->
                        Text("${formatFullDay(date)} · ${amount.label}", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                if (failed) {
                    Text("保存失败，请取消后重新核对。", Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        color = MaterialTheme.colorScheme.error)
                }
                PillboxPrimaryButton("保留出血量", { failed = !onConfirm(false) }, Modifier.testTag("amount-keep"))
                TextButton(
                    onClick = { failed = !onConfirm(true) },
                    modifier = Modifier.fillMaxWidth().testTag("amount-remove").heightIn(min = 48.dp),
                ) { Text("清除出血量", color = MaterialTheme.colorScheme.error) }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().testTag("amount-cancel").heightIn(min = 48.dp),
                ) { Text("取消") }
            }
        }
    }
}
