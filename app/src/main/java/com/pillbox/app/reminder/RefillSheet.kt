package com.pillbox.app.reminder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.reminder.RefillDecision
import com.pillbox.core.model.reminder.RefillPlan
import com.pillbox.core.model.reminder.RefillSettings
import java.time.format.DateTimeFormatter
import java.util.Locale

private val refillDate = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
private val refillTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val berry = Color(0xFFA72B54)
private val blush = Color(0xFFF6E5EB)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefillSheet(
    plan: RefillPlan,
    settings: RefillSettings,
    canNotify: Boolean,
    busy: Boolean,
    error: String?,
    onSettings: (RefillSettings) -> Unit,
    onDecision: (RefillDecision) -> Unit,
    onPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    val saving by rememberUpdatedState(busy)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !saving },
        ),
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        ),
        sheetGesturesEnabled = !busy,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = PillboxColor.Surface,
        contentColor = PillboxColor.OnSurface,
        scrimColor = Color(0x77412C41),
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().testTag("refill-sheet").verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(38.dp, 4.dp)
                .background(Color(0xFFC7BBC6), CircleShape))
            Row(
                Modifier.fillMaxWidth().testTag("refill-toggle")
                    .toggleable(settings.enabled, enabled = !busy, role = Role.Switch) {
                        onSettings(settings.copy(enabled = it))
                    }.heightIn(min = 52.dp).padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(30.dp), tint = berry)
                Text(
                    "备药提醒", Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
                    fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                )
                Switch(
                    checked = settings.enabled, onCheckedChange = null, enabled = !busy,
                    colors = SwitchDefaults.colors(checkedTrackColor = berry, checkedThumbColor = Color.White),
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = blush)
            RefillSummary(plan)
            HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = blush)
            RefillLeadTime(settings, busy, onSettings)
            val status = refillStatus(plan, settings, canNotify)
            Text(
                status, Modifier.fillMaxWidth().testTag("refill-status")
                    .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 6.dp),
                color = PillboxColor.OnSurfaceMuted, fontSize = 14.sp, lineHeight = 20.sp,
                textAlign = TextAlign.Center,
            )
            if (!canNotify) {
                TextButton(
                    onClick = onPermission, enabled = !busy,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                        .testTag("refill-permission").heightIn(min = 48.dp),
                ) { Text("开启通知", color = berry) }
            }
            if (error != null) {
                Text(
                    error, Modifier.fillMaxWidth().padding(6.dp).testTag("refill-error")
                        .semantics { liveRegion = LiveRegionMode.Assertive },
                    color = berry, textAlign = TextAlign.Center,
                )
            }
            val canDecide = !busy && plan.remainingDays > 0 && plan.state.boardId != null
            Button(
                onClick = { onDecision(RefillDecision.PREPARED) },
                enabled = canDecide && plan.state.decision != RefillDecision.PREPARED,
                colors = ButtonDefaults.buttonColors(containerColor = berry, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    .testTag("refill-prepared").heightIn(min = 48.dp),
            ) { Text("已备好", fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold) }
            TextButton(
                onClick = { onDecision(RefillDecision.IGNORED) },
                enabled = canDecide && plan.state.decision != RefillDecision.IGNORED,
                modifier = Modifier.fillMaxWidth().testTag("refill-ignore").heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = PillboxColor.OnSurfaceMuted),
            ) { Text("忽略本次", fontSize = 15.sp, lineHeight = 21.sp) }
        }
    }
}

private fun refillStatus(plan: RefillPlan, settings: RefillSettings, canNotify: Boolean): String {
    val scheduled = plan.state.scheduled
    return when {
        plan.endDate == null -> "当前没有药板计划"
        plan.state.decision == RefillDecision.PREPARED -> "已备好，本板不再提醒"
        plan.state.decision == RefillDecision.IGNORED -> "已忽略本次，本板不再提醒"
        plan.remainingDays == 0 -> "本板计划已结束"
        plan.state.delivered -> "本板已提醒"
        !settings.enabled -> "备药提醒已关闭"
        !canNotify -> "开启通知后才能提醒"
        scheduled != null -> "${scheduled.date.format(refillDate)} ${scheduled.time.format(refillTime)} 提醒"
        plan.reminderDate == null -> "本板计划较短，请缩短提前天数"
        else -> "本次提醒时间已过，本板不会补发"
    }
}

@Composable
private fun RefillSummary(plan: RefillPlan) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp)) {
        val available = maxWidth / LocalDensity.current.fontScale
        val showGift = available >= 268.dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        plan.endDate?.format(refillDate) ?: "暂无计划",
                        fontSize = if (available < 310.dp) 26.sp else 34.sp,
                        lineHeight = if (available < 310.dp) 34.sp else 42.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (plan.endDate != null) {
                        Text("本板结束", fontSize = 13.sp, lineHeight = 19.sp, color = PillboxColor.OnSurfaceVariant)
                    }
                }
                if (plan.remainingDays > 0) {
                    Text(
                        buildAnnotatedString {
                            append(if (available < 220.dp) "含今天 " else "含今天还有 ")
                            withStyle(SpanStyle(color = berry, fontSize = 18.sp, fontWeight = FontWeight.Bold)) {
                                append(plan.remainingDays.toString())
                            }
                            append(" 个计划日")
                        },
                        Modifier.background(Color(0xFFFAEDF1), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 3.dp),
                        fontSize = 13.sp, lineHeight = 21.sp, color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
            if (showGift) RefillGift(Modifier.fillMaxWidth(0.35f).aspectRatio(1.32f))
        }
    }
}

@Composable
private fun RefillLeadTime(settings: RefillSettings, busy: Boolean, onSettings: (RefillSettings) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp)) {
        val stack = maxWidth / LocalDensity.current.fontScale < 268.dp
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text("提前提醒", fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
            Row(
                Modifier.fillMaxWidth(if (stack) 1f else 0.6f).selectableGroup()
                    .background(blush, CircleShape),
            ) {
                for (days in RefillSettings.quickDays) {
                    val selected = settings.daysBefore == days
                    Box(
                        Modifier.weight(1f).testTag("refill-days-$days").clip(CircleShape)
                            .background(if (selected) berry else Color.Transparent)
                            .selectable(selected, enabled = !busy, role = Role.RadioButton) {
                                if (!selected) onSettings(settings.copy(daysBefore = days))
                            }.heightIn(min = 48.dp).padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$days 天", color = if (selected) Color.White else PillboxColor.OnSurfaceVariant,
                            fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

/** 以 132 × 100 的画布绘制包装纸、折边、吊牌和棉绳。 */
@Composable
private fun RefillGift(modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width / 132f, pivot = Offset.Zero) {
            scale(1f, 0.36f, pivot = Offset(67f, 75f)) {
                drawOval(
                    Brush.radialGradient(listOf(Color(0x886B3E42), Color.Transparent), Offset(67f, 75f), 66f),
                    Offset(1f, 9f), Size(132f, 132f),
                )
            }
            val top = Path().apply {
                moveTo(6f, 55f)
                lineTo(36f, 8f)
                quadraticTo(37f, 5f, 41f, 6f)
                lineTo(121f, 18f)
                quadraticTo(126f, 19f, 124f, 24f)
                lineTo(98f, 76f)
                close()
            }
            drawPath(top, Brush.linearGradient(listOf(Color(0xFFFFF3F1), Color(0xFFE8C8C2)), Offset(40f, 5f), Offset(90f, 74f)))
            val side = Path().apply {
                moveTo(124f, 21f)
                quadraticTo(128f, 26f, 124f, 39f)
                lineTo(99f, 90f)
                lineTo(92f, 78f)
                close()
            }
            drawPath(side, Brush.horizontalGradient(listOf(Color(0xFFC49791), Color(0xFFE6BEB9)), 96f, 127f))
            val front = Path().apply {
                moveTo(6f, 55f)
                quadraticTo(6f, 54f, 10f, 55f)
                lineTo(95f, 73f)
                quadraticTo(100f, 74f, 99f, 89f)
                quadraticTo(98f, 92f, 94f, 91f)
                lineTo(11f, 74f)
                quadraticTo(5f, 73f, 6f, 55f)
                close()
            }
            drawPath(front, Brush.linearGradient(listOf(Color(0xFFF5DBD6), Color(0xFFCDA8A2)), Offset(30f, 60f), Offset(26f, 79f)))
            drawPath(Path().apply {
                moveTo(7f, 56f); lineTo(15f, 66f); lineTo(10f, 73f)
                moveTo(96f, 74f); lineTo(90f, 82f); lineTo(98f, 90f)
            }, Color(0x66FFFAF7), style = Stroke(0.8f))
            fun cord(path: Path) {
                translate(0.7f, 1.2f) { drawPath(path, Color(0x4662292D), style = Stroke(3f, cap = StrokeCap.Round)) }
                drawPath(path, Color(0xFFA45059), style = Stroke(2.4f, cap = StrokeCap.Round))
                translate(-0.3f, -0.5f) { drawPath(path, Color(0xFFE79799), style = Stroke(0.9f, cap = StrokeCap.Round)) }
            }
            cord(Path().apply {
                moveTo(84f, 13f)
                cubicTo(79f, 11f, 48f, 63f, 50f, 66f)
                quadraticTo(48f, 80f, 51f, 82f)
                moveTo(20f, 34f)
                cubicTo(26f, 24f, 112f, 35f, 112f, 53f)
                quadraticTo(114f, 59f, 111f, 65f)
            })
            val tag = Path().apply {
                moveTo(63f, 35f); lineTo(77f, 38f); lineTo(82f, 47f)
                lineTo(68f, 72f); lineTo(39f, 64f); lineTo(54f, 39f); close()
            }
            translate(1f, 1.5f) { drawPath(tag, Color(0x33563128)) }
            drawPath(tag, Color(0xFFFFF7F3))
            val leaf = Color(0xFFD49895)
            drawLine(leaf, Offset(54f, 62f), Offset(67f, 49f), 0.7f)
            drawPath(Path().apply {
                moveTo(57f, 59f); quadraticTo(52f, 56f, 55f, 51f); quadraticTo(59f, 55f, 57f, 59f)
                moveTo(58f, 59f); quadraticTo(62f, 56f, 66f, 58f); quadraticTo(63f, 61f, 58f, 59f)
                moveTo(62f, 54f); quadraticTo(59f, 49f, 63f, 46f); quadraticTo(65f, 51f, 62f, 54f)
                moveTo(64f, 53f); quadraticTo(67f, 48f, 71f, 49f); quadraticTo(69f, 53f, 64f, 53f)
            }, leaf)
            cord(Path().apply {
                moveTo(36f, 44f)
                quadraticTo(53f, 35f, 69f, 34f)
                cubicTo(23f, 29f, 53f, -8f, 69f, 34f)
                cubicTo(107f, 7f, 108f, 55f, 69f, 34f)
                quadraticTo(81f, 46f, 86f, 59f)
            })
            drawCircle(Color(0xFF8E3B48), 3.5f, Offset(69f, 34f))
            cord(Path().apply { moveTo(68f, 37f); quadraticTo(66f, 32f, 71f, 31f) })
        }
    }
}
