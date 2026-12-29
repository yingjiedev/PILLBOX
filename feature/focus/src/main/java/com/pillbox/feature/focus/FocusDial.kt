package com.pillbox.feature.focus

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// 给短时倒计时留更多刻度。15 分钟在弧顶，180 分钟在终点。
private fun dialPosition(minutes: Int) = 1.1f * minutes / (minutes + 18f)
private fun dialMinutes(position: Float) = (18f * position / (1.1f - position)).roundToInt().coerceIn(1, 180)

private fun Offset.degrees() = Math.toDegrees(atan2(y, x).toDouble()).toFloat()

/** 计时后按实际已用时间定位，不从界面动画反推时长。 */
@Composable
internal fun FocusDial(
    diameter: Dp,
    clock: String,
    label: String,
    detail: String?,
    progress: Float? = null,
    durationMinutes: Int? = null,
    onMinutes: ((Int) -> Unit)? = null,
) {
    val setMinutes by rememberUpdatedState(onMinutes)
    val cursor by rememberUpdatedState(durationMinutes?.let(::dialPosition))
    val dial = if (onMinutes == null) Modifier else Modifier.pointerInput(Unit) {
        // 在外圈起拖才调整时长，表盘中央仍可纵向滚动页面。
        awaitEachGesture {
            val down = awaitFirstDown()
            val center = Offset(size.width / 2f, size.width / 2f)
            if ((down.position - center).getDistance() !in size.width * .34f..size.width * .5f) return@awaitEachGesture
            var lastAngle = (down.position - center).degrees()
            var position = cursor ?: 0f
            drag(down.id) { change ->
                val angle = (change.position - center).degrees()
                val delta = (angle - lastAngle + 540f) % 360f - 180f
                lastAngle = angle
                position = (position + delta / 270f).coerceIn(0f, 1f)
                setMinutes?.invoke(dialMinutes(position))
                change.consume()
            }
        }
    }
    BoxWithConstraints(
        modifier = Modifier.size(diameter, diameter * .92f).flowerArc(progress, cursor).then(dial)
            .semantics(mergeDescendants = true) {
                if (onMinutes != null && durationMinutes != null) {
                    progressBarRangeInfo = ProgressBarRangeInfo(durationMinutes.toFloat(), 1f..180f, 178)
                    stateDescription = "$durationMinutes 分钟"
                    setProgress { value ->
                        onMinutes(value.roundToInt().coerceIn(1, 180))
                        true
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val unit = maxWidth
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(unit * .018f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.Timer, null, Modifier.size(unit * .075f), tint = PillboxColor.Period)
                DialCaption(label, unit * .56f)
            }
            BasicText(
                text = clock,
                modifier = Modifier.widthIn(max = unit * .69f).heightIn(max = unit * .21f),
                style = MaterialTheme.typography.displayLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF210D20),
                    lineHeight = 1.08.em,
                    fontFeatureSettings = "tnum",
                ),
                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 76.sp),
                softWrap = false,
                maxLines = 1,
            )
            if (detail != null) DialCaption(detail, unit * .66f)
        }
    }
}

@Composable
private fun DialCaption(text: String, width: Dp) {
    BasicText(
        text = text,
        modifier = Modifier.widthIn(max = width),
        style = MaterialTheme.typography.bodyLarge.copy(color = PillboxColor.OnSurface, lineHeight = 1.25.em),
        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 18.sp),
        softWrap = false,
        maxLines = 1,
    )
}

private fun Modifier.flowerArc(progress: Float?, position: Float?) = drawWithCache {
    val w = size.width
    val center = Offset(w * .5f, w * .50f)
    val radius = w * .426f
    val thickness = w * .055f
    val arcStart = 135f
    val arcSweep = 270f
    // 待机时花瓣只标出所选时长。启动后才用色带表示实际进度。
    val filled = arcSweep * (progress ?: 0f).coerceIn(0f, 1f)
    val pointer = if (progress == null) arcSweep * (position ?: 0f) else filled
    val angle = Math.toRadians((arcStart + pointer).toDouble())
    val cursor = center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
    val bounds = center - Offset(radius, radius)
    val extent = Size(radius * 2, radius * 2)
    val track = Brush.linearGradient(
        listOf(Color(0xFFE8D9EC), Color(0xFFE7E6FA)),
        Offset(w * .47f, 0f), Offset(w, w * .8f),
    )
    val rose = Brush.linearGradient(
        0f to Color(0xFFD884AE), .28f to Color(0xFFFFC3DE),
        .56f to Color(0xFFDF92B8), .84f to Color(0xFFF8B9D8), 1f to Color(0xFFC598CF),
        start = Offset(w * .24f, 0f), end = Offset(w * .59f, w * .9f),
    )
    val satin = Brush.radialGradient(
        .84f to Color(0x00B35583), .88f to Color(0x36B35583), .94f to Color(0x22FFFFFF),
        .988f to Color(0x74FFFFFF), 1f to Color(0xAAFFFFFF),
        center = center, radius = radius + thickness / 2,
    )
    val edge = Stroke(thickness + 1.8.dp.toPx(), cap = StrokeCap.Round)
    val band = Stroke(thickness, cap = StrokeCap.Round)
    val petalLength = w * .056f
    val petal = Path().apply {
        val r = petalLength
        moveTo(0f, 0f)
        cubicTo(-.48f * r, -.37f * r, -.31f * r, -.65f * r, 0f, -r)
        cubicTo(.31f * r, -.65f * r, .48f * r, -.37f * r, 0f, 0f)
        close()
    }
    val petalTint = Brush.linearGradient(
        listOf(Color(0xFFFFF7F9), Color(0xFFF2A9C4), Color(0xFFFFE4EF), Color.White),
        Offset(-petalLength * .28f, 0f), Offset(petalLength * .28f, 0f),
    )
    val shadow = Brush.radialGradient(
        listOf(Color(0x747A2344), Color(0x00AC578C)),
        center = Offset(0f, petalLength * .18f), radius = petalLength * 1.36f,
    )
    val rim = Stroke(.8.dp.toPx())
    onDrawBehind {
        drawArc(Color.White.copy(alpha = .85f), arcStart, arcSweep, false, bounds, extent, style = edge)
        drawArc(track, arcStart, arcSweep, false, bounds, extent, style = band)
        if (filled > 0f) {
            drawArc(rose, arcStart, filled, false, bounds, extent, style = band)
            drawArc(satin, arcStart, filled, false, bounds, extent, style = band)
        }
        if (progress == null) {
            for (index in 0..36) {
                val theta = Math.toRadians((arcStart + arcSweep * index / 36).toDouble())
                val unit = Offset(cos(theta).toFloat(), sin(theta).toFloat())
                drawLine(Color(0xFFCA9EB9), center + unit * (radius - w * .041f),
                    center + unit * (radius - w * if (index % 6 == 0) .075f else .056f), 1.dp.toPx())
            }
        }
        translate(cursor.x, cursor.y) {
            drawCircle(shadow, petalLength * 1.45f, Offset.Zero)
            repeat(4) { index ->
                rotate(index * 90f, Offset.Zero) {
                    drawPath(petal, petalTint)
                    drawPath(petal, Color.White, style = rim)
                }
            }
            drawCircle(Color.White, petalLength * .08f, Offset.Zero)
        }
    }
}
