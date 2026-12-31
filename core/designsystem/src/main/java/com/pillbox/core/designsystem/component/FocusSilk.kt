package com.pillbox.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** 窗口只铺浅底色。山湖随表盘滚动，历史区不会透出图案。 */
internal fun Modifier.focusSilk() = background(
    Brush.verticalGradient(
        0f to Color(0xFFFDE7F5),
        .40f to Color(0xFFFFF7FC),
        .62f to Color(0xFFFFF3FA),
        1f to Color(0xFFEEEAFE),
    ),
)
