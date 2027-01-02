package com.pillbox.feature.period

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pillbox.core.designsystem.R as DesignR
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.CommonSymptomPreferences

@Composable
internal fun CommonSymptoms(
    selected: Set<CommonSymptom>,
    preferences: CommonSymptomPreferences,
    onChange: (CommonSymptom, Boolean) -> Unit,
    onPreferences: (CommonSymptomPreferences) -> Boolean,
) {
    var expanded by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    val requester = remember { BringIntoViewRequester() }
    Column(Modifier.fillMaxWidth().testTag("symptoms-104").bringIntoViewRequester(requester)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).testTag("common-toggle").clip(RoundedCornerShape(12.dp))
                    .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
                    .clickable(role = Role.Button) { expanded = !expanded }.heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("常用症状", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    color = PillboxColor.OnSurface)
                Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    null, Modifier.size(20.dp), tint = PillboxColor.OnSurfaceVariant)
                if (!expanded && selected.isNotEmpty()) {
                    Text("已记 ${selected.size} 项", color = PillboxColor.OnSurfaceMuted,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (expanded) {
                Row(
                    Modifier.testTag("common-manage").clip(RoundedCornerShape(12.dp))
                        .semantics { contentDescription = "管理常用症状" }
                        .clickable(role = Role.Button) { managing = true }
                        .heightIn(min = 48.dp).padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp), tint = PillboxColor.Accent)
                    Text("自定义", color = PillboxColor.Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
        if (expanded) {
            LaunchedEffect(Unit) {
                withFrameNanos { }
                requester.bringIntoView()
            }
            val visible = preferences.order.filter { it in preferences.visible }
            val hidden = preferences.order.filter { it in selected && it !in preferences.visible }
            if (visible.isEmpty()) {
                Text("暂未选择常用症状", color = PillboxColor.OnSurfaceMuted, style = MaterialTheme.typography.bodyMedium)
            } else {
                CommonChoices(visible, selected, onChange)
            }
            if (hidden.isNotEmpty()) {
                Text(
                    hidden.joinToString("、") { it.label } + "已记录，已隐藏。可在自定义中恢复显示。",
                    Modifier.padding(top = 8.dp),
                    color = PillboxColor.OnSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    if (managing) {
        ManageSymptoms(preferences, onDismiss = { managing = false }, onSave = onPreferences)
    }
}

@Composable
private fun CommonChoices(
    visible: List<CommonSymptom>,
    selected: Set<CommonSymptom>,
    onChange: (CommonSymptom, Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 68.dp), contentAlignment = Alignment.Center) {
        val columns = if (maxWidth < with(LocalDensity.current) { 15.sp.toDp() * 12 + 96.dp }) 2 else 4
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            visible.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { symptom ->
                        val checked = symptom in selected
                        val tint = if (checked) PillboxColor.Accent else PillboxColor.JournalInk
                        Column(
                            Modifier.weight(1f).testTag("common-${symptom.name}").clip(RoundedCornerShape(12.dp))
                                .toggleable(checked, role = Role.Checkbox) { onChange(symptom, it) }
                                .semantics { contentDescription = "常用症状，${symptom.label}" }.heightIn(min = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.size(60.dp, 40.dp), contentAlignment = Alignment.Center) {
                                if (checked) {
                                    Image(ImageBitmap.imageResource(DesignR.drawable.journal_wash), null,
                                        Modifier.size(58.dp, 36.dp).rotate(-8f), alpha = .68f,
                                        contentScale = ContentScale.FillBounds)
                                }
                                SymptomMark(symptom, tint)
                                if (checked) Icon(Icons.Outlined.Check, null,
                                    Modifier.align(Alignment.BottomEnd).size(15.dp)
                                        .background(PillboxColor.Accent, CircleShape).padding(2.dp), tint = Color.White)
                            }
                            Text(symptom.label, fontSize = 13.sp, lineHeight = 19.sp, color = tint,
                                fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ManageSymptoms(
    preferences: CommonSymptomPreferences,
    onDismiss: () -> Unit,
    onSave: (CommonSymptomPreferences) -> Boolean,
) {
    var order by remember { mutableStateOf(preferences.order) }
    var visible by remember { mutableStateOf(preferences.visible) }
    var failed by remember { mutableStateOf(false) }
    fun move(symptom: CommonSymptom, offset: Int) {
        val index = order.indexOf(symptom)
        val target = index + offset
        if (target in order.indices) order = order.toMutableList().apply { add(target, removeAt(index)) }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = PillboxColor.Surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("自定义常用症状", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text("勾选要显示的症状，用箭头调整顺序。隐藏后仍保留历史记录。",
                    Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant)
                order.forEachIndexed { index, symptom ->
                    key(symptom) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val checked = symptom in visible
                            Row(
                                Modifier.weight(1f).testTag("common-visible-${symptom.name}")
                                    .toggleable(checked, role = Role.Checkbox) {
                                        visible = if (it) visible + symptom else visible - symptom
                                    }.heightIn(min = 48.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked, onCheckedChange = null)
                                Text(symptom.label)
                            }
                            IconButton(
                                onClick = { move(symptom, -1) },
                                modifier = Modifier.size(48.dp).testTag("common-up-${symptom.name}"),
                                enabled = index > 0,
                            ) {
                                Icon(Icons.Outlined.KeyboardArrowUp, "上移${symptom.label}")
                            }
                            IconButton(
                                onClick = { move(symptom, 1) },
                                modifier = Modifier.size(48.dp).testTag("common-down-${symptom.name}"),
                                enabled = index < order.lastIndex,
                            ) {
                                Icon(Icons.Outlined.KeyboardArrowDown, "下移${symptom.label}")
                            }
                        }
                    }
                }
                if (failed) {
                    Text("保存失败，请重试。", Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("common-cancel").heightIn(min = 48.dp)) {
                        Text("取消")
                    }
                    TextButton(
                        onClick = {
                            failed = !onSave(CommonSymptomPreferences(order, visible))
                            if (!failed) onDismiss()
                        },
                        modifier = Modifier.testTag("common-done").heightIn(min = 48.dp),
                    ) {
                        Text("完成")
                    }
                }
            }
        }
    }
}

@Composable
private fun SymptomMark(symptom: CommonSymptom, ink: Color) {
    Canvas(Modifier.size(34.dp)) {
        withTransform({ scale(size.width / 32f, size.height / 32f, pivot = Offset.Zero) }) {
            val stroke = Stroke(1.45f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val detail = Path()
            val outline = Path().apply {
                when (symptom) {
                    CommonSymptom.HEADACHE -> {
                        moveTo(11f, 29f)
                        lineTo(11f, 25f)
                        cubicTo(2f, 19f, 5f, 6f, 16f, 6f)
                        quadraticTo(24f, 6f, 24f, 15f)
                        lineTo(27f, 20f)
                        lineTo(24f, 20f)
                        lineTo(24f, 24f)
                        quadraticTo(24f, 26f, 18f, 25f)
                        lineTo(18f, 29f)
                        detail.moveTo(16f, 2f)
                        detail.lineTo(11f, 12f)
                        detail.lineTo(16f, 11f)
                        detail.lineTo(13f, 18f)
                    }
                    CommonSymptom.BACKACHE -> {
                        moveTo(7f, 3f)
                        cubicTo(13f, 18f, 5f, 16f, 6f, 29f)
                        moveTo(25f, 3f)
                        cubicTo(19f, 18f, 27f, 16f, 26f, 29f)
                        moveTo(6.5f, 23f)
                        quadraticTo(16f, 26f, 25.5f, 23f)
                        moveTo(16f, 3f)
                        lineTo(16f, 10f)
                        repeat(3) { index ->
                            val y = 14f + index * 3f
                            detail.moveTo(12f, y)
                            detail.quadraticTo(16f, y - 2f, 20f, y)
                        }
                    }
                    CommonSymptom.BLOATING -> {
                        moveTo(10f, 3f)
                        cubicTo(11f, 10f, 1f, 18f, 9f, 27f)
                        quadraticTo(16f, 31f, 23f, 27f)
                        cubicTo(31f, 18f, 21f, 10f, 22f, 3f)
                        moveTo(15f, 18f)
                        quadraticTo(16f, 19f, 17f, 18f)
                        detail.moveTo(13f, 14f)
                        detail.lineTo(9f, 18f)
                        detail.lineTo(13f, 22f)
                        detail.moveTo(19f, 14f)
                        detail.lineTo(23f, 18f)
                        detail.lineTo(19f, 22f)
                    }
                    CommonSymptom.FATIGUE -> {
                        moveTo(5f, 10f)
                        lineTo(25f, 10f)
                        lineTo(25f, 22f)
                        lineTo(5f, 22f)
                        close()
                        moveTo(28f, 14f)
                        lineTo(28f, 18f)
                        drawRect(PillboxColor.Accent, Offset(8f, 13f), androidx.compose.ui.geometry.Size(4f, 6f))
                    }
                    CommonSymptom.DIARRHEA -> {
                        moveTo(15f, 3f)
                        cubicTo(14f, 8f, 9f, 8f, 8f, 16f)
                        cubicTo(7f, 24f, 25f, 24f, 24f, 16f)
                        cubicTo(23f, 8f, 18f, 8f, 17f, 3f)
                        detail.moveTo(8f, 26f)
                        detail.cubicTo(13f, 21f, 18f, 31f, 24f, 26f)
                    }
                    CommonSymptom.NAUSEA -> {
                        drawCircle(ink, 12.5f, Offset(16f, 16f), style = stroke)
                        moveTo(9f, 13f)
                        quadraticTo(11f, 10f, 13f, 13f)
                        moveTo(19f, 13f)
                        quadraticTo(21f, 10f, 23f, 13f)
                        detail.moveTo(9f, 21f)
                        detail.cubicTo(14f, 15f, 18f, 25f, 23f, 19f)
                    }
                }
            }
            drawPath(outline, ink, style = stroke)
            drawPath(detail, PillboxColor.Accent, style = stroke)
        }
    }
}
