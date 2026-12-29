package com.pillbox.feature.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.PillboxPageHeader
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun TodayHeader(
    today: LocalDate,
    onSettings: () -> Unit,
    onQuick: () -> Unit,
    onChooseDate: () -> Unit,
    artworkHeight: Dp,
    week: @Composable () -> Unit,
) {
    var expanded by rememberSaveable(today) { mutableStateOf(false) }
    PillboxPageHeader("今日", Modifier.padding(start = 8.dp)) {
        Row {
            IconButton(onSettings) { Icon(Icons.Outlined.Settings, "设置") }
            IconButton(onQuick) { Icon(Icons.Outlined.Add, "快速记录") }
        }
    }
    val showButterfly = !expanded && LocalDensity.current.fontScale <= 1.25f
    Box(Modifier.fillMaxWidth().heightIn(min = if (showButterfly) artworkHeight else 0.dp)) {
        if (showButterfly) {
            // 丝带随可用宽度延伸，日期和操作保留独立的触控区域。
            Canvas(Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val ribbon = Path().apply {
                    moveTo(0f, h * .68f)
                    cubicTo(w * .25f, h * .88f, w * .29f, h * .36f, w * .57f, h * .64f)
                    cubicTo(w * .78f, h * .85f, w * .87f, h * .91f, w, h * .74f)
                    cubicTo(w * .87f, h * .87f, w * .83f, h * 1.19f, w * .56f, h * .82f)
                    cubicTo(w * .33f, h * .50f, w * .25f, h * 1.02f, 0f, h * .68f)
                    close()
                }
                drawPath(ribbon, Brush.horizontalGradient(
                    listOf(Color.Transparent, Color(0x61F8BCDF), Color(0x74FFFFFF), Color.Transparent),
                ))
                drawPath(ribbon, Color.White.copy(alpha = .55f), style = Stroke(.65.dp.toPx()))
            }
            Image(
                painterResource(R.drawable.first_day_butterfly), null,
                Modifier.align(Alignment.BottomEnd).width(228.dp).heightIn(max = artworkHeight),
            )
        }
        Column {
            Row(
                Modifier.clickable(
                    role = Role.Button, onClickLabel = if (expanded) "收起周历" else "展开周历",
                ) { expanded = !expanded }.heightIn(min = 48.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    today.format(DateTimeFormatter.ofPattern("M月d日  E", Locale.CHINA)),
                    Modifier.weight(1f, fill = false), style = if (LocalDensity.current.fontScale > 1.25f) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.headlineLarge,
                )
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    null, tint = PillboxColor.OnSurfaceVariant)
            }
            if (expanded) {
                week()
                TextButton(
                    onClick = onChooseDate,
                    modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp).semantics {
                        contentDescription = "选择服药日期，${today.year}年${today.monthValue}月"
                    },
                ) { Text("选择其他日期") }
            }
        }
    }
}

@Composable
internal fun TaskRow(
    icon: ImageVector,
    title: String,
    onOpen: () -> Unit,
    summary: @Composable () -> Unit,
    action: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val stacked = with(LocalDensity.current) { fontScale > 1.25f || maxWidth < 300.sp.toDp() }
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "打开$title", onClick = onOpen)
                        .heightIn(min = 56.dp).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(icon, null, Modifier.size(30.dp), tint = PillboxColor.Accent)
                    Column {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        CompositionLocalProvider(LocalContentColor provides PillboxColor.OnSurfaceVariant) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium, summary)
                        }
                    }
                }
                if (!stacked) action()
            }
            if (stacked) Box(Modifier.align(Alignment.End)) { action() }
        }
    }
}
