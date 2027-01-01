package com.pillbox.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor

enum class LightButtonStyle(
    val background: Color,
    val height: Dp,
    val radius: Dp,
    val inset: Dp,
) {
    Card(PillboxColor.LightAction, 44.dp, 13.dp, 12.dp),
    Compact(PillboxColor.Surface, 38.dp, 12.dp, 22.dp),
    Wide(PillboxColor.Surface, 48.dp, 16.dp, 12.dp),
}

/** 浅底只覆盖可见部分，上下留白也接收点按。 */
@Composable
fun PillboxLightButton(
    text: String,
    onClick: () -> Unit,
    style: LightButtonStyle,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
) {
    val shape = RoundedCornerShape(style.radius)
    Row(
        modifier = modifier
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = (48.dp - style.height) / 2)
            .background(if (enabled) style.background else PillboxColor.Outline, shape)
            .heightIn(min = style.height)
            .padding(horizontal = style.inset, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val iconSize = 20.dp
        val gap = 4.dp
        if (leadingIcon != null) {
            Icon(
                leadingIcon, null, Modifier.padding(end = gap).size(iconSize),
                tint = if (enabled) PillboxColor.LightActionIcon else PillboxColor.OnSurfaceMuted,
            )
        }
        Text(
            text, Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelLarge,
            fontSize = if (style == LightButtonStyle.Compact) 15.sp else 16.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) PillboxColor.LightActionInk else PillboxColor.OnSurfaceMuted,
            textAlign = TextAlign.Center,
        )
        // 给图标留出对称空间，使文字本身对齐按钮中心。
        if (leadingIcon != null) Spacer(Modifier.width(iconSize + gap))
    }
}
