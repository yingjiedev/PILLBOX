package com.pillbox.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import com.pillbox.core.designsystem.theme.PillboxColor

/** 窗口只铺浅底色。山湖随表盘滚动，历史区不会透出图案。 */
internal fun Modifier.focusSilk() = background(
    Brush.verticalGradient(
        0f to PillboxColor.JournalTop,
        .54f to PillboxColor.JournalMiddle,
        1f to PillboxColor.JournalBottom,
    ),
)
