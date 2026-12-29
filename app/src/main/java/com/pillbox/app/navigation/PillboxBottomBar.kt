package com.pillbox.app.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.pillboxShadow
import com.pillbox.core.designsystem.theme.PillboxColor

/**
 * 底部导航栏。
 *
 * 设计稿为悬浮胶囊：白色圆角容器浮在页面之上，选中项有浅粉胶囊底。
 * - 图标与文字同时保留，不使用仅图标的紧凑形态。
 * - 选中状态同时由形状（选中胶囊）与文字（加粗）表达，颜色只作辅助识别。
 * - 标签使用 sp 并允许系统字号缩放；触控目标不小于 48dp。
 */
@Composable
fun PillboxBottomBar(
    selectedTab: PillboxTab,
    onTabSelected: (PillboxTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pillboxShadow(CircleShape)
            .border(1.dp, PillboxColor.Surface, CircleShape)
            .clip(CircleShape)
            .background(PillboxColor.Surface.copy(alpha = .83f))
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillboxTab.entries.forEach { tab ->
            PillboxBottomBarItem(
                tab = tab,
                selected = tab == selectedTab,
                onClick = { onTabSelected(tab) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 单个底部入口。
 *
 * 选中时显示浅粉胶囊底（形状提示），同时把选中状态写入语义树（读屏提示）。
 */
@Composable
private fun PillboxBottomBarItem(
    tab: PillboxTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = animateColorAsState(
        if (selected) PillboxColor.JournalRose else PillboxColor.OnSurface,
        tween(160), label = "导航文字",
    ).value
    val selection = animateColorAsState(
        if (selected) PillboxColor.JournalSelection else PillboxColor.JournalSelection.copy(alpha = 0f),
        tween(160), label = "导航选中背景",
    ).value

    Column(
        modifier = modifier
            // 合并边界放在最外层：它自身携带的整项描述与选中状态
            // 会和 selectable 提供的点击动作、Tab 角色合并成同一个朗读项。
            // 选中状态由 `selected` + `Role.Tab` 表达，不再另设 stateDescription，
            // 避免读屏重复播报「已选中」。
            .semantics(mergeDescendants = true) {
                contentDescription = "${tab.title}，${tab.description}"
                this.selected = selected
            }
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
            )
            .clip(CircleShape)
            .background(selection)
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(24.dp),
            )
        }
        // 文字提示：选中时加粗，标签始终可见。
        Text(
            text = tab.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics {},
        )
    }
}
