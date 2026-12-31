package com.pillbox.core.designsystem.component

import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor

internal class PageBackdrop {
    var source by mutableStateOf<PageLayer?>(null)
}

internal class PageLayer(val layer: GraphicsLayer, val scroll: ScrollState)

internal val LocalPageBackdrop = staticCompositionLocalOf<PageBackdrop?> { null }

/**
 * 复用正文的绘制指令，把视口下方的部分延伸到底栏背后。
 * 滚动、焦点和读屏仍使用 Scaffold 留出的真实视口，末项可以完整滚到栏上方。
 */
@Composable
fun Modifier.pillboxPageScroll(state: ScrollState): Modifier {
    val backdrop = LocalPageBackdrop.current ?: return verticalScroll(state)
    val layer = rememberGraphicsLayer()
    DisposableEffect(backdrop, layer, state) {
        val page = PageLayer(layer, state)
        backdrop.source = page
        onDispose {
            if (backdrop.source === page) backdrop.source = null
        }
    }
    return verticalScroll(state).drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
}

@Composable
private fun Modifier.pageContinuation(top: Dp): Modifier {
    val backdrop = LocalPageBackdrop.current ?: return this
    return drawBehind {
        val page = backdrop.source ?: return@drawBehind
        if (!page.scroll.canScrollForward) return@drawBehind
        val offset = page.scroll.value + page.scroll.viewportSize + top.toPx()
        translate((size.width - page.layer.size.width) / 2f, -offset) {
            drawLayer(page.layer)
        }
    }
}

/** 只对胶囊范围内的背景做模糊，图标、文字和滑块保持清晰。 */
@Composable
fun PillboxFloatingBar(content: @Composable () -> Unit) {
    val insets = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
    val gap = 10.dp
    Box(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        contentAlignment = Alignment.TopCenter,
    ) {
        Spacer(
            Modifier.matchParentSize()
                .clipToBounds()
                .pageContinuation(0.dp)
                .background(
                    Brush.verticalGradient(
                        0f to PillboxColor.BackgroundBottom.copy(alpha = 0f),
                        .9f to PillboxColor.BackgroundBottom,
                    ),
                ),
        )
        Box(
            Modifier.padding(horizontal = 14.dp, vertical = gap)
                .widthIn(max = 560.dp),
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Spacer(
                    Modifier.matchParentSize()
                        .clip(CircleShape)
                        .blur(12.dp)
                        .background(PillboxColor.BackgroundBottom)
                        .pageContinuation(gap),
                )
            }
            content()
        }
    }
}
