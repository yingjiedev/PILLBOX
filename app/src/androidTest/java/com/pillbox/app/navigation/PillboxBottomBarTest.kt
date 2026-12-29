package com.pillbox.app.navigation

import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.designsystem.theme.PillboxTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
