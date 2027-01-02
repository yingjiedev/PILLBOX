package com.pillbox.feature.medbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillBoard
import java.time.LocalDate

/** 开关即时提交，面板只显示外部传入的实际状态。关闭面板不会再次写入。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContinuousBoardSheet(
    board: PillBoard,
    enabled: Boolean,
    error: String?,
    onEnabledChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val end = board.endDate
    val available = board.lastPlannedDate == null &&
        end <= LocalDate.MAX.minusDays(PillBoard.DEFAULT_PILL_COUNT.toLong())
    val active = available && enabled
    val largeType = LocalDensity.current.fontScale >= 1.5f
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        ),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = PillboxColor.Surface,
        scrimColor = Color(0x55422B4A),
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(34.dp, 4.dp).background(Color(0xFFD4C8D1), CircleShape))
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp).testTag("continuous-board-switch")
                    .toggleable(value = active, enabled = available, role = Role.Switch, onValueChange = onEnabledChange)
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (largeType) "自动接续" else "自动接续下一板",
                    Modifier.weight(1f).semantics { heading() },
                    color = PillboxColor.OnSurface,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Switch(checked = active, onCheckedChange = null, enabled = available)
            }
            Text(
                when {
                    !available -> "本板无法自动接续。"
                    active && largeType -> "每板连续记录\n不会自动打卡"
                    active -> "每板自动接续记录计划，不自动打卡。"
                    else -> "开启后每板自动接续，不自动打卡。"
                },
                Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceMuted,
            )
            HorizontalDivider(Modifier.padding(horizontal = 4.dp, vertical = 16.dp), color = PillboxColor.Divider)
            ContinuousBoardDates(end, active)
            if (error != null) {
                Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp).heightIn(min = 48.dp),
                shape = CircleShape,
            ) {
                Text("知道了", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContinuousBoardDates(end: LocalDate, active: Boolean) {
    val next = if (end == LocalDate.MAX) end else end.plusDays(1)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        // 跨年或放大字体时先让出装饰图的空间，日期和说明按实际宽度换行。
        val showCards = end.year == next.year &&
            maxWidth >= with(LocalDensity.current) { 16.sp.toDp() * 12 + 112.dp }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (active) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            next.recordLabel(end),
                            fontSize = if (next.year == end.year) 30.sp else 24.sp,
                            lineHeight = 36.sp,
                            fontWeight = FontWeight.Bold,
                            color = PillboxColor.Accent,
                        )
                        Text("下一板开始", style = MaterialTheme.typography.labelLarge, color = PillboxColor.Accent)
                    }
                } else {
                    Text("自动接续已关闭", style = MaterialTheme.typography.headlineMedium, color = PillboxColor.OnSurface)
                }
                Text(
                    if (LocalDensity.current.fontScale >= 1.5f && end.year != next.year) {
                        "当前板至\n${end.recordLabel(next)}"
                    } else "当前板至 ${end.recordLabel(next)}",
                    Modifier.background(Color(0xFFFAF1F5), RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    color = PillboxColor.OnSurface, style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (showCards) BoardSleeves()
        }
    }
}

/** 无交互的叠卡装饰。以 112 × 96 为绘制坐标，浅色边缘表现纸套的凹口与压纹。 */
@Composable
private fun BoardSleeves() {
    Canvas(Modifier.size(112.dp, 96.dp)) {
        scale(size.width / 112f, size.height / 96f, pivot = Offset.Zero) {
            translate(33f, 5f) { rotate(13f, Offset(35f, 35f)) { drawSleeve(front = false) } }
            translate(9f, 17f) { rotate(9f, Offset(35f, 35f)) { drawSleeve(front = true) } }
        }
    }
}

private fun DrawScope.drawSleeve(front: Boolean) {
    val sleeve = Path().apply {
        moveTo(6f, 0f)
        lineTo(22f, 0f)
        cubicTo(27f, 7f, 43f, 7f, 48f, 0f)
        lineTo(64f, 0f)
        quadraticTo(70f, 0f, 70f, 6f)
        lineTo(70f, 64f)
        quadraticTo(70f, 70f, 64f, 70f)
        lineTo(6f, 70f)
        quadraticTo(0f, 70f, 0f, 64f)
        lineTo(0f, 6f)
        quadraticTo(0f, 0f, 6f, 0f)
        close()
    }
    for (i in 1..5) {
        translate(i * .7f, i + 1f) {
            drawPath(sleeve, Color(0x0C772042))
            drawPath(sleeve, Color(0x06772042), style = Stroke(i * 1.4f))
        }
    }
    val colors = if (front) listOf(Color(0xFFFFE9F0), Color(0xFFE5AEBE))
        else listOf(Color(0xFFF8D9E2), Color(0xFFCB92A5))
    drawPath(sleeve, Brush.linearGradient(colors, Offset.Zero, Offset(68f, 78f)))
    drawPath(sleeve, Color(0x70FFFFFF), style = Stroke(.8f))
    if (!front) return
    val leaf = Path().apply {
        moveTo(22f, 46f)
        cubicTo(23f, 33f, 35f, 28f, 49f, 26f)
        cubicTo(43f, 39f, 38f, 45f, 22f, 46f)
        moveTo(19f, 50f)
        quadraticTo(26f, 40f, 37f, 36f)
    }
    translate(0f, 1f) { drawPath(leaf, Color(0xB0FFFFFF), style = Stroke(.9f)) }
    drawPath(leaf, Color(0x629E405F), style = Stroke(.9f))
}
