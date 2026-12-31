package com.pillbox.feature.period

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.imageResource
import com.pillbox.core.designsystem.R as DesignR
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SleepLevel
import kotlin.math.roundToInt

private val GlyphStroke = Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** 四组图标共用 48 × 40 的画布坐标，水彩随列宽变化，图标保持等比。 */
@Composable
internal fun SymptomGlyph(level: SymptomLevel, selected: Boolean, modifier: Modifier = Modifier) {
    val wash = if (selected) ImageBitmap.imageResource(DesignR.drawable.journal_wash) else null
    val ink = if (selected) PillboxColor.JournalRose else Color(0xFF582F40)
    Canvas(modifier) {
        if (wash != null) drawSelectionWash(wash)
        val ratio = minOf(size.width / 48f, size.height / 40f)
        withTransform({
            translate(center.x - 24f * ratio, center.y - 20f * ratio)
            scale(ratio, ratio, pivot = Offset.Zero)
        }) {
            when (level) {
                is SymptomLevel.Pain -> drawWave(level.level, ink)
                is SymptomLevel.Mood -> drawFace(level.level, ink)
                is SymptomLevel.Energy -> drawBattery(level.level, ink)
                is SymptomLevel.Sleep -> drawMoon(level.level, ink)
            }
        }
    }
}

private fun DrawScope.drawSelectionWash(wash: ImageBitmap) {
    val width = minOf(size.width * .94f, size.height * 1.9f)
    fun stroke(w: Float, h: Float, angle: Float, alpha: Float) {
        rotate(angle) {
            val left = (center.x - w / 2).roundToInt()
            drawWash(wash, left, left + w.roundToInt(), h.roundToInt(), alpha)
        }
    }
    stroke(width, size.height * .86f, -8f, .48f)
    stroke(width * .82f, size.height, 6f, .36f)
}

private inline fun DrawScope.outline(ink: Color, path: Path.() -> Unit) {
    drawPath(Path().apply(path), ink, style = GlyphStroke)
}

private fun DrawScope.drawWave(level: PainLevel, ink: Color) = outline(ink) {
    when (level) {
        PainLevel.NONE -> {
            moveTo(6f, 21.5f)
            cubicTo(19f, 14.5f, 25f, 26f, 41.5f, 19.5f)
        }
        PainLevel.MILD -> {
            moveTo(6f, 22.5f)
            cubicTo(13f, 18f, 17f, 15f, 25f, 20f)
            quadraticTo(34f, 26f, 42f, 19f)
        }
        PainLevel.MODERATE -> {
            moveTo(5.5f, 19f)
            cubicTo(17f, 8f, 22f, 25f, 31f, 16f)
            cubicTo(37f, 10f, 39f, 20f, 43f, 18f)
            moveTo(5f, 26f)
            cubicTo(17f, 15f, 22f, 32f, 35f, 22f)
        }
        PainLevel.SEVERE -> {
            moveTo(1.5f, 26f)
            cubicTo(5f, 25f, 5.5f, 15f, 10f, 15f)
            cubicTo(13.5f, 15f, 13f, 26f, 17f, 26f)
            cubicTo(21f, 26f, 21f, 14f, 25f, 14f)
            cubicTo(29f, 14f, 28f, 25f, 32f, 25f)
            cubicTo(36f, 25f, 35f, 13f, 39f, 13f)
            cubicTo(43f, 13f, 42f, 25f, 46.5f, 23f)
        }
    }
}

private fun DrawScope.drawFace(level: MoodLevel, ink: Color) {
    drawOval(ink, Offset(8f, 5f), Size(32f, 30f), style = GlyphStroke)
    if (level == MoodLevel.IRRITABLE) {
        drawCircle(ink, 1.6f, Offset(17.5f, 19f))
        drawCircle(ink, 1.6f, Offset(30.5f, 19f))
    }
    outline(ink) {
        if (level == MoodLevel.IRRITABLE) {
            moveTo(15f, 14f)
            lineTo(21f, 16.5f)
            moveTo(33f, 14f)
            lineTo(27f, 16.5f)
        } else {
            moveTo(14.5f, 18f)
            quadraticTo(17.5f, 21f, 20.5f, 17.5f)
            moveTo(27.5f, 17.5f)
            quadraticTo(30.5f, 21f, 33.5f, 18f)
        }
        moveTo(20.5f, 26f)
        quadraticTo(24f, if (level == MoodLevel.CALM) 29f else 22f, 27.5f, 26f)
    }
}

private fun DrawScope.drawBattery(level: EnergyLevel, ink: Color) {
    val bars = when (level) {
        EnergyLevel.HIGH -> 3
        EnergyLevel.MEDIUM -> 2
        EnergyLevel.LOW -> 1
    }
    drawRoundRect(ink, Offset(3.5f, 11.5f), Size(38f, 17f), CornerRadius(4f), style = GlyphStroke)
    drawRoundRect(ink, Offset(41.5f, 16.5f), Size(3f, 7f), CornerRadius(1.5f), style = GlyphStroke)
    repeat(bars) {
        drawRoundRect(Color(0xFFE28FA7), Offset(7f + 11f * it, 14.5f), Size(8.5f, 11f), CornerRadius(2f))
    }
}

private fun DrawScope.drawMoon(level: SleepLevel, ink: Color) = outline(ink) {
    if (level == SleepLevel.BAD) {
        moveTo(18.5f, 31f)
        cubicTo(1f, 28f, 6f, 3f, 26f, 4f)
        cubicTo(20f, 9f, 20f, 17f, 28f, 21.7f)
        moveTo(14f, 17f)
        quadraticTo(16.5f, 20f, 19f, 16.5f)
        // 云朵接在月牙的轮廓两端，保持背景水彩透出。
        moveTo(25f, 25.5f)
        cubicTo(27f, 19f, 37f, 19f, 38f, 26f)
        cubicTo(46f, 24f, 47f, 37f, 31f, 33f)
        cubicTo(17f, 40f, 14f, 23f, 25f, 25.5f)
    } else {
        moveTo(26f, 5f)
        cubicTo(6f, 4f, 1f, 32f, 22f, 35.5f)
        quadraticTo(35f, 37f, 39.5f, 24.5f)
        cubicTo(27f, 29f, 17f, 15f, 26f, 5f)
        close()
        moveTo(15f, 21f)
        quadraticTo(18f, 24.5f, 21f, 20.5f)
        if (level == SleepLevel.GOOD) {
            moveTo(38f, 5f)
            quadraticTo(38f, 10.5f, 43.5f, 10.5f)
            quadraticTo(38f, 10.5f, 38f, 16f)
            quadraticTo(38f, 10.5f, 32.5f, 10.5f)
            quadraticTo(38f, 10.5f, 38f, 5f)
            close()
        }
    }
}
