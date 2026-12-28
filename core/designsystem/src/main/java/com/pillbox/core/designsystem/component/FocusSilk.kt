package com.pillbox.core.designsystem.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** 以窗口为坐标绘制丝带，滚动历史和计时刷新都不改变背景位置。 */
internal fun Modifier.focusSilk() = drawWithCache {
    val w = size.width
    val h = size.height
    val base = Brush.linearGradient(
        0f to Color(0xFFFCE7F3),
        .38f to Color(0xFFFCF5FA),
        .74f to Color(0xFFF3F2FE),
        1f to Color(0xFFECEFFE),
        start = Offset(w * .24f, 0f),
        end = Offset(w * .74f, h),
    )
    fun light(x: Float, y: Float, tone: Color, spread: Float) = Brush.radialGradient(
        listOf(tone, tone.copy(alpha = 0f)),
        center = Offset(x * w, y * h),
        radius = (spread * w).coerceAtLeast(1f),
    )
    val lights = listOf(
        light(.77f, .04f, Color(0x7CF4CDE4), .54f),
        light(.08f, .25f, Color(0x8CFFDCEE), .44f),
        light(.94f, .36f, Color(0x98DFE1FF), .46f),
        light(.44f, .33f, Color(0xDEFFFBFD), .43f),
        light(.06f, .49f, Color(0x6EFADBE9), .35f),
    )
    // 每条丝带由高光边缘和下方逐渐消隐的半透明面组成。
    fun fold(y: Float, a: Float, b: Float, end: Float, tint: Color): Pair<Path, Brush> {
        val edge = Path().apply {
            moveTo(0f, h * y)
            cubicTo(w * .42f, h * a, w * .62f, h * b, w, h * end)
        }
        val sheen = Brush.verticalGradient(
            listOf(tint, Color.White.copy(alpha = .02f)),
            minOf(y, end, a, b) * h, (maxOf(y, end, a, b) + .04f) * h,
        )
        return edge to sheen
    }
    val folds = listOf(
        fold(.118f, .116f, -.012f, .083f, Color(0x51FFF1F8)),
        fold(.151f, .104f, .061f, .148f, Color(0x92FFFFFF)),
        fold(.19f, .14f, .30f, .119f, Color(0x78FFFFFF)),
        fold(.44f, .481f, .69f, .47f, Color(0x51FFD9ED)),
        fold(.457f, .49f, .69f, .49f, Color(0x59FFFFFF)),
        fold(.51f, .594f, .631f, .493f, Color(0x70FFFFFF)),
    ).map { (edge, brush) ->
        val face = Path().apply {
            addPath(edge)
            val bottom = edge.getBounds().bottom + h * .06f
            lineTo(w, bottom)
            lineTo(0f, bottom)
            close()
        }
        Triple(edge, face, brush)
    }
    val hairline = Stroke(.65.dp.toPx())
    onDrawBehind {
        drawRect(base)
        lights.forEach { drawRect(it) }
        folds.forEach { (edge, face, brush) ->
            drawPath(face, brush)
            drawPath(edge, Color.White.copy(alpha = .9f), style = hairline)
        }
    }
}
