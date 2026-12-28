package com.pillbox.core.designsystem.component

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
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
        val visible = (maxWidth / minCellWidth.coerceAtLeast(48.dp)).toInt().coerceIn(1, 7)
        val gridWidth = maxWidth * 7 / visible
        val last = 7 - visible
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        val range = scroll.maxValue
        fun offset(first: Int) = (first.coerceIn(0, last) * (range.toFloat() / last.coerceAtLeast(1))).roundToInt()
        val first by remember(range, last) {
            derivedStateOf { (scroll.value.toFloat() / range.coerceAtLeast(1) * last).roundToInt() }
        }
        LaunchedEffect(selectedColumn, range, last) {
            if (range != Int.MAX_VALUE && last > 0) {
                scroll.scrollTo(offset((selectedColumn ?: 0) - visible / 2))
            }
        }
        Column {
            if (last > 0) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        modifier = Modifier.size(48.dp),
                        enabled = first > 0,
                        onClick = { scope.launch { scroll.animateScrollTo(offset(first - 1)) } },
                    ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "向前一列") }
                    Text(
                        "第 ${first + 1}–${first + visible} 列",
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    IconButton(
                        modifier = Modifier.size(48.dp),
                        enabled = first < last,
                        onClick = { scope.launch { scroll.animateScrollTo(offset(first + 1)) } },
                    ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "向后一列") }
                }
            }
            // 使用整列宽度，避免初次定位和按键平移时两边各显示半个日期。
            val grid = if (last == 0) Modifier.fillMaxWidth()
                else Modifier.horizontalScroll(scroll).width(gridWidth)
            Column(grid, verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
        }
    }
}
