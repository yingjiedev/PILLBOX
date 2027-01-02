package com.pillbox.feature.medbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillSlot
import kotlin.random.Random

private val Ink = Color(0xFF361121)
private val Berry = PillboxColor.Accent

/** 露出当前粒所在的一排，完整的逐粒操作见下方的本板记录。 */
@Composable
internal fun MedboxSleeve(
    slots: List<PillSlot>,
    current: PillSlot,
    modifier: Modifier = Modifier,
) {
    val row = (current.index - 1) / 7
    val tablets = remember(slots, row) { slots.drop(row * 7).take(7) }
    val paper = remember { paperGrain() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 纸套按 730 × 354 的原稿等比绘制，放大字号时只让袋身向下延伸。
        val unit = maxWidth / 730f
        // 把袋身投影放在药板背后，避免半圆缺口处透出矩形阴影。
        Spacer(
            Modifier.matchParentSize().padding(top = unit * 135)
                .dropShadow(
                    RoundedCornerShape(unit * 38),
                    Shadow(radius = 6.dp, color = Color(0x1CAC3C70), offset = DpOffset(0.dp, 3.dp)),
                ),
        )
        Spacer(
            Modifier.fillMaxWidth().padding(horizontal = unit * 20).height(unit * 186)
                .dropShadow(
                    RoundedCornerShape(unit * 46),
                    Shadow(radius = 8.dp, color = Color(0x13AB4266), offset = DpOffset(0.dp, 2.dp)),
                )
                .drawWithCache {
                    val ratio = size.width / 690f
                    val sheet = Brush.verticalGradient(listOf(Color(0xFFFFF8F6), Color(0xFFFFEEEB)), endY = 180f)
                    onDrawBehind {
                        scale(ratio, pivot = Offset.Zero) {
                            val shape = CornerRadius(46f)
                            val bounds = Size(690f, 186f)
                            drawRoundRect(sheet, size = bounds, cornerRadius = shape)
                            drawRoundRect(paper, size = bounds, cornerRadius = shape)
                            drawRoundRect(Color.White, size = bounds, cornerRadius = shape, style = Stroke(2f))
                            tablets.forEachIndexed { index, slot ->
                                translate(62f + index * 94.33f, 62f) {
                                    drawTablet(slot, current.index == slot.index)
                                }
                            }
                        }
                    }
                },
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = unit * 110).heightIn(min = unit * 244)
                .paperPocket(paper)
                .padding(start = unit * 52, end = unit * 35, top = unit * 49, bottom = unit * 43),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Text("优思悦", color = Ink, fontSize = 27.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
            Text("第 ${current.index} 粒 · ${current.kind.label}", color = Ink, fontSize = 15.sp, lineHeight = 21.sp)
        }
    }
}

private fun DrawScope.drawTablet(slot: PillSlot, current: Boolean) {
    val taken = slot.log != null
    val placebo = slot.kind == PillKind.PLACEBO
    if (current) drawCircle(Berry, 39.5f, Offset.Zero, style = Stroke(4f))
    val colors = when {
        slot.recorded -> listOf(Color(0xFFECCFCD), Color(0xFFFFF9F7), Color.White)
        placebo -> listOf(Color.White, Color(0xFFFFF9E8), Color(0xFFD3AD96))
        current -> listOf(Color(0xFFFFADC1), Color(0xFFFA779B), Color(0xFFBE375D))
        else -> listOf(Color(0xFFFFE8EF), Color(0xFFFFD2DD), Color(0xFFE6A0AB))
    }
    drawCircle(Color(0x21B96679), 31f, Offset(0f, 1.5f))
    drawCircle(Brush.linearGradient(colors, Offset(-20f, -24f), Offset(20f, 24f)), 31f, Offset.Zero)
    drawCircle(
        Brush.radialGradient(listOf(Color(0x33FFFFFF), Color.Transparent), Offset(-9f, -12f), 41f),
        28f, Offset.Zero,
    )
    if (slot.notTaken) {
        drawLine(Berry, Offset(-15f, 0f), Offset(15f, 0f), 6f, StrokeCap.Square)
    } else if (taken) {
        drawLine(Berry, Offset(-15f, 0f), Offset(-4f, 11f), 5f, StrokeCap.Square)
        drawLine(Berry, Offset(-4f, 11f), Offset(16f, -10f), 5f, StrokeCap.Square)
    } else {
        drawArc(Color.White, 158f, 137f, false, Offset(-30f, -30f), Size(60f, 60f), style = Stroke(1.6f))
        if (!current && !placebo) {
            val score = Offset(19f, -19f)
            val light = Offset(1.5f, 1.5f)
            drawLine(Color(0xFFF19BAF), -score, score, 2.2f, StrokeCap.Round)
            drawLine(Color.White, light - score, light + score, 2f, StrokeCap.Round)
        }
    }
}

private fun Modifier.paperPocket(paper: Brush): Modifier = drawWithCache {
    val ratio = size.width / 730f
    val h = size.height / ratio
    val pocket = Path().apply {
        moveTo(0f, 0f)
        lineTo(300f, 8f)
        cubicTo(320f, 8f, 319f, 11f, 325f, 21f)
        cubicTo(342f, 55f, 388f, 55f, 405f, 21f)
        cubicTo(411f, 11f, 410f, 8f, 430f, 8f)
        lineTo(730f, 0f)
        lineTo(730f, h - 38f)
        quadraticTo(730f, h, 692f, h)
        lineTo(38f, h)
        quadraticTo(0f, h, 0f, h - 38f)
        close()
    }
    val folds = Path().apply {
        moveTo(0f, 0f)
        quadraticTo(3f, -6f, 20f, -9f)
        lineTo(20f, 2f)
        close()
        moveTo(730f, 0f)
        quadraticTo(727f, -6f, 710f, -9f)
        lineTo(710f, 2f)
        close()
    }
    val blush = Brush.linearGradient(
        listOf(Color(0xFFFFEBF0), Color(0xFFFFE9F2), Color(0xFFFBE3ED)), Offset.Zero, Offset(700f, h),
    )
    // 随文字变大淡出左侧纹样，避免纹线穿过字形。
    val fade = (52f + 123.sp.toPx() / ratio).coerceIn(258f, 655f)
    val rose = Brush.horizontalGradient(listOf(Color.Transparent, Color(0x85E46B92)), fade, fade + 70f)
    val waves = engraving()
    onDrawBehind {
        scale(ratio, pivot = Offset.Zero) {
            drawPath(folds, Color(0xFFF5B9CB))
            drawPath(pocket, blush)
            drawPath(pocket, paper)
            clipPath(pocket) {
                translate(top = h - 244f) {
                    drawPath(waves, rose, style = Stroke(1f))
                }
                translate(top = 2f) { drawPath(pocket, Color.White, style = Stroke(2f)) }
            }
            drawPath(pocket, Color(0xFFE9B0C1), style = Stroke(1.5f))
        }
    }
}

/** 三组贝塞尔曲线，第二、三组沿第一组的两侧边缘展开。 */
private fun engraving() = Path().apply {
    for (i in 0..23) {
        val t = i / 23f
        moveTo(321f + 45f * t, 249f)
        cubicTo(389f + 49f * t, 196f + 6f * t, 427f + 80f * t, 14f + 185f * t, 638f - 71f * t, 136f + 73f * t - 22f * t * t)
    }
    for (i in 0..19) {
        val t = i / 19f
        moveTo(555f + 83f * t, 100f + 22f * t + 14f * t * t)
        cubicTo(610f + 58f * t, 90f + 26f * t, 603f + 93f * t, -23f + 114f * t, 740f, -12f + 93f * t)
    }
    for (i in 0..30) {
        val t = i / 30f
        moveTo(349f + 105f * t, 248f)
        cubicTo(430f + 30f * t, 164f + 108f * t, 492f, 208f + 139f * t, 567f, 187f + 105f * t)
        cubicTo(636f, 168f + 73f * t, 651f + 32f * t, 86f + 133f * t + 30f * t * t, 740f, 81f + 145f * t)
    }
}

/** 纸纤维用固定种子的微小明暗线平铺，只生成一次，滚动和打卡时不会闪动。 */
private fun paperGrain(): Brush {
    val tile = ImageBitmap(128, 128)
    val canvas = Canvas(tile)
    val random = Random(41)
    val shade = Paint().apply {
        color = Color(0x12BA697A)
        strokeWidth = 1f
    }
    val shine = Paint().apply {
        color = Color(0x55FFFFFF)
        strokeWidth = 1f
    }
    val offset = Offset(0f, 1f)
    repeat(1100) {
        val start = Offset(random.nextFloat() * 128f, random.nextFloat() * 128f)
        val end = start + Offset(random.nextFloat() * 7f + 1f, random.nextFloat() * 7f - 5f)
        canvas.drawLine(start, end, shade)
        canvas.drawLine(start + offset, end + offset, shine)
    }
    return ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
}
