package com.pillbox.feature.today

import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.PillboxPageTitle
import com.pillbox.core.designsystem.component.pageDateLabel
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val WingColor = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.86f) })

@Composable
internal fun TodayHeader(
    today: LocalDate,
    onSettings: () -> Unit,
    onQuick: (() -> Unit)?,
    onChooseDate: (() -> Unit)?,
    artworkHeight: Dp,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillboxPageTitle("今日", Modifier.weight(1f))
        IconButton(onSettings, Modifier.size(48.dp)) { Icon(Icons.Outlined.Settings, "设置") }
        if (onQuick != null) IconButton(onQuick) { Icon(Icons.Outlined.Add, "快速记录") }
    }

    val weekday = today.format(DateTimeFormatter.ofPattern("E", Locale.CHINA))
    val month = "${today.monthValue}月"
    val day = today.dayOfMonth.toString()
    val largeText = LocalDensity.current.fontScale > 1.25f
    // 羽翼和日期分别定位，让左上翼延伸到月份上方，不挤压数字。
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 324.dp
        val digitWidth = minOf(87.dp, maxWidth * .25f)
        if (!largeText) {
            Image(
                painterResource(R.drawable.first_day_butterfly), contentDescription = null,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
                    .fillMaxWidth(if (narrow) .53f else .61f).height(artworkHeight),
                colorFilter = WingColor,
            )
        }
        val date = "${today.year}年$month${day}日，$weekday"
        val dateAction = if (onChooseDate == null) {
            Modifier.semantics { contentDescription = date }
        } else {
            Modifier.clickable(role = Role.Button, onClick = onChooseDate)
                .semantics { contentDescription = "选择日期，$date" }
        }
        Row(
            Modifier.align(Alignment.CenterStart).then(dateAction)
                .heightIn(min = 48.dp)
                .padding(start = 5.dp, top = if (largeText) 0.dp else minOf(42.dp, artworkHeight * .22f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (largeText) {
                Text(
                    today.pageDateLabel(), Modifier.weight(1f, fill = false).clearAndSetSemantics {},
                    style = MaterialTheme.typography.bodyLarge, color = PillboxColor.OnSurfaceVariant,
                )
                if (onChooseDate != null) Icon(Icons.Default.KeyboardArrowDown, null)
            } else {
                DayNumber(day, digitWidth, minOf(digitWidth * .8f, artworkHeight * .58f))
                VerticalDivider(
                    Modifier.padding(horizontal = 8.dp).height(42.dp),
                    color = PillboxColor.JournalRose.copy(alpha = .75f),
                )
                val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp)
                Column(Modifier.clearAndSetSemantics {}) {
                    Text(month, style = style)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(weekday, style = style)
                        if (onChooseDate != null) Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

// 按嵌入字体的实际字形边界居中，避免系统行距和字体回退改变大日期的可见尺寸。
// 完整日期和操作由外层按钮统一朗读。大字号模式使用上方的普通文本。
@Composable
private fun DayNumber(day: String, width: Dp, height: Dp) {
    val context = LocalContext.current
    val paint = remember(context) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = context.resources.getFont(R.font.journal_date)
            textSize = 256f
            color = PillboxColor.JournalDate.toArgb()
        }
    }
    val bounds = remember(day, paint) {
        Rect().apply { paint.getTextBounds(day, 0, day.length, this) }
    }
    Canvas(Modifier.width(width).height(height)) {
        val scaleY = size.height / bounds.height()
        val scaleX = minOf(scaleY, size.width / bounds.width())
        drawIntoCanvas { canvas ->
            canvas.save()
            canvas.translate(size.width / 2, size.height / 2)
            canvas.scale(scaleX, scaleY)
            canvas.nativeCanvas.drawText(day, -bounds.exactCenterX(), -bounds.exactCenterY(), paint)
            canvas.restore()
        }
    }
}
