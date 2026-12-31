package com.pillbox.feature.focus

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.collectLatest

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
    paused: Boolean = false,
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
                position = (position + delta / SWEEP).coerceIn(0f, 1f)
                setMinutes?.invoke(dialMinutes(position))
                change.consume()
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(diameter * .99f), contentAlignment = Alignment.TopCenter) {
        // 湖平线与弧线两端齐平。水彩与数字分层，旋转和秒数刷新均不重绘背景。
        Lake(Modifier.align(Alignment.BottomCenter).widthIn(max = diameter * 1.18f).height(diameter * .37f))
        Box(
            modifier = Modifier.size(diameter, diameter * .92f).timerArc(progress).then(dial)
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
            val unit = diameter
            Fan(
                position = progress ?: cursor ?: 0f,
                diameter = diameter,
                paused = paused,
                modifier = Modifier.align(Alignment.TopStart),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(unit * .012f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.Timer, null, Modifier.size(unit * .066f), tint = PillboxColor.Period)
                    DialCaption(label, unit * .44f)
                }
                BasicText(
                    text = clock,
                    modifier = Modifier.widthIn(max = unit * .67f).heightIn(max = unit * .225f),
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
                if (detail != null) DialCaption(detail, unit * .64f, secondary = true)
            }
        }
    }
}

@Composable
private fun DialCaption(text: String, width: Dp, secondary: Boolean = false) {
    BasicText(
        text = text,
        modifier = Modifier.widthIn(max = width),
        style = MaterialTheme.typography.bodyLarge.copy(color = PillboxColor.OnSurface, lineHeight = 1.25.em),
        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = if (secondary) 16.sp else 18.sp),
        softWrap = false,
        maxLines = 1,
    )
}

@Composable
private fun Lake(modifier: Modifier) {
    Image(
        painter = painterResource(R.drawable.focus_lake),
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = modifier.fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val fade = Brush.verticalGradient(
                    0f to Color.Transparent, .14f to Color.Black,
                    .80f to Color.Black, 1f to Color.Transparent,
                )
                // 短屏缩小画面并淡出两边，保持花瓣和落日的比例。
                val sides = Brush.horizontalGradient(
                    0f to Color.Transparent, .12f to Color.Black,
                    .88f to Color.Black, 1f to Color.Transparent,
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(fade, blendMode = BlendMode.DstIn)
                    if (size.width > size.height * 3f) drawRect(sides, blendMode = BlendMode.DstIn)
                }
            },
    )
}

private const val RADIUS = .43f
private const val FAN_PERIOD_NANOS = 24_000_000_000f
private const val FAN_SIZE = .12f
private const val START = 135f
private const val SWEEP = 270f

private fun direction(position: Float): Offset {
    val angle = Math.toRadians((START + SWEEP * position.coerceIn(0f, 1f)).toDouble())
    return Offset(cos(angle).toFloat(), sin(angle).toFloat())
}

private fun Modifier.timerArc(progress: Float?) = drawWithCache {
    val w = size.width
    val center = Offset(w * .5f, w * .5f)
    val radius = w * RADIUS
    val thickness = w * .046f
    val bounds = center - Offset(radius, radius)
    val extent = Size(radius * 2, radius * 2)
    val edge = Stroke(thickness + 1.4.dp.toPx(), cap = StrokeCap.Round)
    val band = Stroke(thickness, cap = StrokeCap.Round)
    val marks = (0..36).map { index ->
        val unit = direction(index / 36f)
        val length = if (index % 6 == 0) .078f else .058f
        (center + unit * (radius - w * .04f)) to (center + unit * (radius - w * length))
    }
    onDrawBehind {
        drawArc(Color.White.copy(alpha = .85f), START, SWEEP, false, bounds, extent, style = edge)
        drawArc(Color(0xFFE4D7F0), START, SWEEP, false, bounds, extent, style = band)
        if (progress != null && progress > 0f) {
            drawArc(Color(0xFFC66691), START, SWEEP * progress.coerceAtMost(1f), false, bounds, extent, style = band)
        }
        for ((from, to) in marks) drawLine(Color(0xFFBD6087), from, to, 1.dp.toPx())
    }
}

/** 指针的位置由时长或实际进度决定。自转只更新小图层，暂停、离屏和系统禁用动画时不请求帧。 */
@Composable
private fun Fan(position: Float, diameter: Dp, paused: Boolean, modifier: Modifier) {
    val unit = direction(position)
    val angle = remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    if (visible && !paused) {
        LaunchedEffect(Unit) {
            val motion = coroutineContext[MotionDurationScale]
            snapshotFlow { motion?.scaleFactor ?: 1f }.collectLatest { scale ->
                if (scale <= 0f) return@collectLatest
                var last = withInfiniteAnimationFrameNanos { it }
                while (true) {
                    val now = withInfiniteAnimationFrameNanos { it }
                    val fraction = (now - last) / (FAN_PERIOD_NANOS * scale)
                    angle.floatValue = (angle.floatValue + 360f * fraction) % 360f
                    last = now
                }
            }
        }
    }
    Box(
        modifier.size(diameter * FAN_SIZE)
            .absoluteOffset {
                val halfTravel = (1f - FAN_SIZE) / 2
                val origin = Offset(halfTravel, halfTravel) + unit * RADIUS
                IntOffset((diameter * origin.x).roundToPx(), (diameter * origin.y).roundToPx())
            }
            .onVisibilityChanged { visible = it }
            .graphicsLayer { rotationZ = angle.floatValue }
            .drawWithCache {
                val r = size.width * .46f
                val petal = Path().apply {
                    moveTo(0f, 0f)
                    cubicTo(-.48f * r, -.37f * r, -.31f * r, -.65f * r, 0f, -r)
                    cubicTo(.31f * r, -.65f * r, .48f * r, -.37f * r, 0f, 0f)
                    close()
                }
                val tint = Brush.linearGradient(
                    listOf(Color(0xFFFFEFF6), Color(0xFFF295B9), Color(0xFFFFDCEB), Color.White),
                    Offset(-r * .28f, 0f), Offset(r * .28f, 0f),
                )
                val rim = Stroke(.7.dp.toPx())
                onDrawBehind {
                    translate(center.x, center.y) {
                        repeat(4) { index ->
                            rotate(index * 90f, Offset.Zero) {
                                drawPath(petal, tint)
                                drawPath(petal, Color.White, style = rim)
                            }
                        }
                        drawCircle(Color.White, r * .08f, Offset.Zero)
                    }
                }
            },
    )
}
