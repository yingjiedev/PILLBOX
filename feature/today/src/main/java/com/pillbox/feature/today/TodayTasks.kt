package com.pillbox.feature.today

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor

/** 同一列中的动作共用宽度。大字体时整块移到摘要下面，仍从正文左边缘开始。 */
@Composable
internal fun TaskRow(
    icon: ImageVector,
    title: String,
    onOpen: () -> Unit,
    summary: @Composable () -> Unit,
    accessory: (@Composable () -> Unit)? = null,
    action: @Composable (stacked: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val actionWidth = with(density) { maxOf(112.dp, 93.sp.toDp() + 16.dp) }
        val stacked = density.fontScale > 1.25f || maxWidth < actionWidth + 164.dp
        Column {
            Row(verticalAlignment = if (accessory == null) Alignment.CenterVertically else Alignment.Top) {
                Row(
                    Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "打开$title", onClick = onOpen)
                        .heightIn(min = 56.dp).padding(end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.padding(top = if (accessory == null) 0.dp else 12.dp)
                            .size(33.dp).background(PillboxColor.AccentContainer, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, Modifier.size(21.dp), tint = PillboxColor.JournalRose)
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                title, Modifier.padding(top = if (accessory == null) 0.dp else 12.dp),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
                            )
                            accessory?.invoke()
                        }
                        CompositionLocalProvider(LocalContentColor provides PillboxColor.JournalInk) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 17.sp), summary)
                        }
                    }
                }
                if (!stacked) Box(Modifier.width(actionWidth)) { action(false) }
            }
            if (stacked) {
                Box(Modifier.padding(start = 44.dp, top = 6.dp).fillMaxWidth()) { action(true) }
            }
        }
    }
}

/** 文字、尾部图标和 48 dp 点击区使用同一条边线，只有主操作显示底色。 */
@Composable
internal fun TaskAction(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    primary: Boolean = false,
    alignEnd: Boolean = false,
) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = if (alignEnd) Alignment.TopCenter else Alignment.Center,
    ) {
        Row(
            Modifier.fillMaxWidth()
                .background(if (primary) PillboxColor.JournalAction else Color.Transparent, MaterialTheme.shapes.extraSmall)
                .heightIn(min = 32.dp).padding(start = 10.dp, end = if (primary) 10.dp else 1.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (alignEnd) 8.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = if (primary) PillboxColor.OnAccent else PillboxColor.JournalInk
            Text(
                label, Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = ink,
                textAlign = when {
                    alignEnd -> TextAlign.End
                    primary || icon == null -> TextAlign.Center
                    else -> TextAlign.Start
                },
            )
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = ink)
        }
    }
}
