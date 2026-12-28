package com.pillbox.core.designsystem.component

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 表头和所有行一起滚动，窄屏也为每个等宽单元格留出独立的触控区域。 */
@Composable
fun SevenColumnGrid(
    minCellWidth: Dp = 48.dp,
    selectedColumn: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minimum = minCellWidth.coerceAtLeast(48.dp) * 7
        val scroll = rememberScrollState()
        LaunchedEffect(selectedColumn, scroll.maxValue) {
            if (selectedColumn != null && scroll.maxValue != Int.MAX_VALUE) {
                scroll.scrollTo(scroll.maxValue * selectedColumn.coerceIn(0, 6) / 6)
            }
        }
        val grid = if (maxWidth < minimum) {
            Modifier.horizontalScroll(scroll).width(minimum)
        } else {
            Modifier.fillMaxWidth()
        }
        Column(
            modifier = grid,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    }
}
