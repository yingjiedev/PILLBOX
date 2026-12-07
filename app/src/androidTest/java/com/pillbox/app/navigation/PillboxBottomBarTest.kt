package com.pillbox.app.navigation

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.designsystem.theme.PillboxTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 底部栏的读屏语义回归测试。
 *
 * 用合并后的语义树断言：标签描述、Tab 角色、点击动作与选中状态
 * 必须落在同一个可朗读节点上，否则 TalkBack 会把状态与名称分开朗读。
 */
@RunWith(AndroidJUnit4::class)
class PillboxBottomBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun contentDescription(tab: PillboxTab) = "${tab.title}，${tab.description}"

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
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "已选中",
                ),
            )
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
