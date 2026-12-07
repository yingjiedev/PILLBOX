package com.pillbox.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor

/**
 * 底部导航栏。
 *
 * - 图标与文字同时保留，不使用仅图标的紧凑形态。
 * - 选中状态同时由形状（圆角指示条）与文字（加粗并加选中提示）表达，
 *   颜色只作辅助识别。
 * - 通过 [WindowInsets.navigationBars] 适配手势导航条与安全区域。
 * - 标签使用 sp 并允许系统字号缩放；触控目标不小于 48dp。
 */
@Composable
fun PillboxBottomBar(
    selectedTab: PillboxTab,
    onTabSelected: (PillboxTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(PillboxColor.Surface),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(PillboxColor.Divider),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top,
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
}

/**
 * 单个底部入口。
 *
 * 选中时在图标上方显示圆角指示条（形状提示），
 * 同时把选中状态写入语义树（读屏提示）。
 */
@Composable
private fun PillboxBottomBarItem(
    tab: PillboxTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = if (selected) PillboxColor.Accent else PillboxColor.OnSurfaceMuted

    Column(
        modifier = modifier
            // 合并边界放在最外层：它自身携带的选中状态、状态描述与整项描述
            // 会和 selectable 提供的点击动作、Tab 角色合并成同一个朗读项。
            .semantics(mergeDescendants = true) {
                contentDescription = "${tab.title}，${tab.description}"
                stateDescription = if (selected) "已选中" else "未选中"
                this.selected = selected
            }
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
            )
            .heightIn(min = 56.dp)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // 形状提示：选中时显示圆角指示条。
        Box(
            modifier = Modifier
                .width(28.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    if (selected) PillboxColor.Accent else Color.Transparent,
                ),
        )
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Icon(
                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(22.dp),
            )
        }
        // 文字提示：选中时加粗，标签始终可见。
        Text(
            text = tab.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) {
                androidx.compose.ui.text.font.FontWeight.Bold
            } else {
                androidx.compose.ui.text.font.FontWeight.Normal
            },
            color = contentColor,
            maxLines = 1,
        )
    }
}
