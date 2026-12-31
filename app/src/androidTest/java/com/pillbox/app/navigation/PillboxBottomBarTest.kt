package com.pillbox.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.pillbox.core.designsystem.component.PillboxFloatingBar
import com.pillbox.core.designsystem.component.PillboxPageBackground
import com.pillbox.core.designsystem.component.pillboxPageScroll
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.designsystem.theme.PillboxTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 底部栏的触控、焦点和读屏语义回归测试。
 *
 * 用合并后的语义树断言：标签描述、Tab 角色、点击动作与选中状态
 * 必须落在同一个可朗读节点上，否则 TalkBack 会把状态与名称分开朗读。
 */
@RunWith(AndroidJUnit4::class)
class PillboxBottomBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun contentDescription(tab: PillboxTab) = "${tab.title}，${tab.description}"

    private fun tab(tab: PillboxTab) = composeRule.onNodeWithContentDescription(contentDescription(tab))

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun backdropBlendsThePageAndClearsWhenTheLastItemIsInView() {
        composeRule.setContent {
            PillboxTheme {
                PillboxPageBackground {
                    Column(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(1f).fillMaxWidth().pillboxPageScroll(rememberScrollState())) {
                            Row(Modifier.height(2000.dp).fillMaxWidth()) {
                                Spacer(Modifier.weight(1f).fillMaxHeight().background(Color.Red))
                                Spacer(Modifier.weight(1f).fillMaxHeight().background(Color.Blue))
                            }
                            Spacer(Modifier.testTag("end").height(52.dp).fillMaxWidth())
                        }
                        PillboxFloatingBar {
                            PillboxBottomBar(PillboxTab.TODAY, {}, Modifier.testTag("bar"))
                        }
                    }
                }
            }
        }
        // 在两个入口间的空白处采样。红蓝交界应混色，直接透出的锐利边界只能取到一种颜色。
        val bar = composeRule.onNodeWithTag("bar")
        fun centerPixel(): Color {
            val pixels = bar.captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2]
        }
        val mixed = centerPixel()
        assertTrue("Expected a blurred boundary, got $mixed", minOf(mixed.red, mixed.blue) > mixed.green + .07f)
        val end = composeRule.onNodeWithTag("end").performScrollTo()
        assertTrue(end.getUnclippedBoundsInRoot().bottom <= bar.getUnclippedBoundsInRoot().top)
        val cleared = centerPixel()
        assertTrue("Expected a clear background, got $cleared", cleared.green > .9f)
    }

    @Test
    fun fastSwitchStretchesTheCapsuleAndReversingRestoresItsOriginalBounds() {
        val selected = mutableStateOf(PillboxTab.TODAY)
        composeRule.setContent {
            PillboxTheme {
                PillboxBottomBar(selected.value, { selected.value = it }, Modifier.testTag("bar"))
            }
        }
        // 从实绘中线取首尾两个底色像素，忽略滑块上方的图标和文字。
        fun indicatorBounds(): IntRange {
            val pixels = composeRule.onNodeWithTag("bar").captureToImage().toPixelMap()
            val filled = (0 until pixels.width).filter {
                pixels[it, pixels.height / 2].toArgb() == PillboxColor.JournalSelection.toArgb()
            }
            return filled.first()..filled.last()
        }

        val resting = indicatorBounds()
        composeRule.mainClock.autoAdvance = false
        tab(PillboxTab.FOCUS).performClick()
        composeRule.mainClock.advanceTimeBy(96)
        val moving = indicatorBounds()
        assertTrue(moving.first > resting.first)
        assertTrue(moving.count().toFloat() / resting.count() in 1.30f..1.45f)
        tab(PillboxTab.TODAY).performClick()
        composeRule.mainClock.autoAdvance = true
        assertEquals(resting, indicatorBounds())
        tab(PillboxTab.TODAY).assertIsSelected()
    }

    @Test
    fun rightToLeftDragClampsAtTheEdgeAndSelectsOnlyTheReleasedTab() {
        val visits = mutableListOf<PillboxTab>()
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                PillboxTheme {
                    PillboxBottomBar(PillboxTab.TODAY, { visits += it })
                }
            }
        }
        tab(PillboxTab.TODAY).performTouchInput {
            down(center)
            moveTo(center - Offset(width * 4f, 0f))
            up()
        }
        composeRule.runOnIdle { assertEquals(listOf(PillboxTab.FOCUS), visits) }
    }

    @Test
    fun pressKeepsCornersClearAndDragMovesOneIndicatorAcrossTheBoundary() {
        composeRule.setContent {
            PillboxTheme { PillboxBottomBar(PillboxTab.MEDBOX, {}) }
        }
        val medbox = tab(PillboxTab.MEDBOX)
        val period = tab(PillboxTab.PERIOD)
        val idle = period.captureToImage().toPixelMap()
        period.performTouchInput { down(center) }
        val pressed = period.captureToImage().toPixelMap()
        for (x in listOf(3, idle.width - 4)) {
            for (y in listOf(3, idle.height - 4)) {
                assertEquals(idle[x, y], pressed[x, y])
            }
        }
        period.performTouchInput { cancel() }

        // 两个入口交界处应被同一块滑动底色填满，外侧恢复为栏底色。
        medbox.performTouchInput {
            down(center)
            moveTo(center + Offset(width * .5f, 0f))
        }
        val left = medbox.captureToImage().toPixelMap()
        val right = period.captureToImage().toPixelMap()
        val y = left.height / 2
        assertNotEquals(idle[3, y], right[3, y])
        assertEquals(left[left.width - 4, y], right[3, y])
        assertEquals(idle[3, y], left[3, y])
        medbox.performTouchInput { cancel() }
        assertEquals(idle[3, y], period.captureToImage().toPixelMap()[3, y])
    }

    @Test
    fun draggingAcrossTabsCommitsOnlyOnReleaseAndCancellationKeepsTheRoute() {
        val selected = mutableStateOf(PillboxTab.TODAY)
        val visits = mutableListOf<PillboxTab>()
        composeRule.setContent {
            PillboxTheme {
                PillboxBottomBar(selected.value, onTabSelected = {
                    visits += it
                    selected.value = it
                })
            }
        }

        val today = tab(PillboxTab.TODAY)
        val focus = tab(PillboxTab.FOCUS)
        today.performTouchInput {
            down(center)
            moveTo(center + Offset(width * 1.2f, 0f))
            moveTo(center + Offset(width * 2.8f, 0f))
        }
        today.assertIsSelected()
        composeRule.runOnIdle { assertEquals(emptyList<PillboxTab>(), visits) }
        today.performTouchInput { up() }
        focus.assertIsSelected()
        today.assertIsNotSelected()

        focus.performTouchInput {
            down(center)
            moveTo(center - Offset(width * 2f, 0f))
            cancel()
        }
        focus.assertIsSelected()
        tab(PillboxTab.MEDBOX).performTouchInput { click() }.assertIsSelected()
        composeRule.runOnIdle { assertEquals(listOf(PillboxTab.FOCUS, PillboxTab.MEDBOX), visits) }
    }

    @Test
    fun narrowBarKeepsFourFocusableTouchTargetsAtDoubleFontScale() {
        lateinit var inputMode: InputModeManager
        composeRule.setContent {
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                PillboxTheme {
                    PillboxBottomBar(PillboxTab.MEDBOX, {}, Modifier.widthIn(max = 292.dp))
                }
            }
        }
        composeRule.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        PillboxTab.entries.forEach {
            tab(it).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                .assertHasClickAction()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
                .performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        }
        tab(PillboxTab.MEDBOX).assertIsSelected()
    }

    @Test
    fun selectedTabExposesDescriptionActionAndSelectedStateOnOneNode() {
        composeRule.setContent {
            PillboxTheme {
                PillboxBottomBar(selectedTab = PillboxTab.TODAY, onTabSelected = {})
            }
        }

        composeRule
            .onNodeWithContentDescription(contentDescription(PillboxTab.TODAY))
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected()
    }

    @Test
    fun unselectedTabExposesDescriptionAndUnselectedState() {
        composeRule.setContent {
            PillboxTheme {
                PillboxBottomBar(selectedTab = PillboxTab.TODAY, onTabSelected = {})
            }
        }

        composeRule
            .onNodeWithContentDescription(contentDescription(PillboxTab.MEDBOX))
            .assertHasClickAction()
            .assertIsNotSelected()
    }

    @Test
    fun everyTabHasADistinctDescription() {
        val descriptions = PillboxTab.entries.map { contentDescription(it) }
        assert(descriptions.distinct().size == PillboxTab.entries.size)
    }
}
