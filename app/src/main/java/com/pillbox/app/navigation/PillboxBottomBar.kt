package com.pillbox.app.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import kotlin.math.roundToInt

/** 路由决定选中项。拖动只预览滑块位置，松手时才切换页面。 */
@Composable
fun PillboxBottomBar(
    selectedTab: PillboxTab,
    onTabSelected: (PillboxTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = PillboxTab.entries
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val selectTab by rememberUpdatedState(onTabSelected)
    var dragPosition by remember(selectedTab, rtl) { mutableStateOf<Float?>(null) }
    // 以入口中心为整数坐标。宽度或系统字号改变后仍能对齐图标。
    val position by animateFloatAsState(
        targetValue = dragPosition ?: selectedTab.ordinal.toFloat(),
        animationSpec = if (dragPosition != null) snap() else spring(dampingRatio = .86f, stiffness = 440f),
        label = "导航滑块",
    )
    val indicatorColor by animateColorAsState(
        if (dragPosition != null) PillboxColor.Action else PillboxColor.AccentContainer,
        tween(120), label = "拖动反馈",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .dropShadow(
                CircleShape,
                Shadow(
                    radius = 14.dp,
                    color = PillboxColor.OnSurfaceVariant.copy(alpha = .16f),
                    offset = DpOffset(0.dp, 4.dp),
                ),
            )
            .clip(CircleShape)
            .background(PillboxColor.Surface.copy(alpha = .90f))
            .border(1.dp, PillboxColor.Surface, CircleShape)
            .padding(6.dp)
            .drawBehind {
                val width = size.width / tabs.size
                val index = position.coerceIn(0f, tabs.lastIndex.toFloat())
                drawRoundRect(
                    color = indicatorColor,
                    topLeft = Offset((if (rtl) tabs.lastIndex - index else index) * width, 0f),
                    size = Size(width, size.height),
                    cornerRadius = CornerRadius(minOf(width, size.height) / 2f),
                )
            }
            .pointerInput(selectedTab, rtl) {
                detectHorizontalDragGestures(
                    onDragCancel = { dragPosition = null },
                    onDragEnd = {
                        val target = dragPosition?.let { tabs[it.roundToInt()] }
                        dragPosition = null
                        if (target != null && target != selectedTab) selectTab(target)
                    },
                ) { change, _ ->
                    val x = if (rtl) size.width - change.position.x else change.position.x
                    dragPosition = (x / size.width * tabs.size - .5f).coerceIn(0f, tabs.lastIndex.toFloat())
                }
            }
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { tab ->
            PillboxBottomBarItem(
                tab = tab,
                selected = tab == selectedTab,
                onClick = { onTabSelected(tab) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PillboxBottomBarItem(
    tab: PillboxTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) .88f else 1f, tween(90), label = "导航按压")
    val contentColor by animateColorAsState(
        when {
            selected -> PillboxColor.OnAccentContainer
            pressed || hovered -> PillboxColor.Accent
            else -> PillboxColor.OnSurface
        },
        tween(120), label = "导航文字",
    )

    Column(
        modifier = modifier
            // 按压只缩放图文，焦点用圆角描边，避免额外的矩形水波纹。
            .then(if (focused) Modifier.border(2.dp, PillboxColor.Accent, CircleShape) else Modifier)
            .semantics(mergeDescendants = true) {
                contentDescription = "${tab.title}，${tab.description}"
                this.selected = selected
            }
            .selectable(
                selected = selected,
                interactionSource = interactions,
                indication = null,
                onClick = onClick,
                role = Role.Tab,
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .heightIn(min = 52.dp)
            .padding(top = 2.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(26.dp),
        )
        Text(
            text = tab.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(top = 1.dp).clearAndSetSemantics {},
        )
    }
}
