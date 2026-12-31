package com.pillbox.app.navigation

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.healthui.HealthKnowledgeDialog
import com.pillbox.core.model.health.BundledHealthContent
import com.pillbox.core.model.health.HealthCardStatus
import com.pillbox.core.model.health.HealthContentReview
import com.pillbox.core.model.health.HealthTopic
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HealthKnowledgeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectedCardIsRevalidatedOnDateChangeAndSavedStateRestore() {
        val start = LocalDate.parse("2026-12-31")
        val date = mutableStateOf(start)
        val bundled = BundledHealthContent.catalog
        val card = bundled.cards.first { it.id == "PAIN_WARM" }.copy(
            title = "合成测试标题",
            actionText = "合成测试正文",
            precautions = "合成测试限制",
            status = HealthCardStatus.READY_GENERAL,
            review = HealthContentReview(start, start, start.plusDays(1)),
        )
        val catalog = bundled.copy(cards = listOf(card))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            PillboxTheme {
                HealthKnowledgeDialog(HealthTopic.PAIN, date.value, onDismiss = {}, catalog = catalog)
            }
        }
        compose.onNodeWithText("合成测试标题").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("合成测试正文").performScrollTo().assertIsDisplayed()
        compose.waitForIdle()
        captureHealthScreenshot("synthetic-article")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("合成测试正文").performScrollTo().assertIsDisplayed()

        compose.runOnIdle { date.value = start.plusDays(1) }
        compose.onNodeWithText("暂无可展示的建议").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("合成测试正文").assertDoesNotExist()
        compose.onNodeWithText("合成测试标题").assertDoesNotExist()
        compose.onNodeWithText("合成测试限制").assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("暂无可展示的建议").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("合成测试正文").assertDoesNotExist()
        compose.onNodeWithText("健康建议，仅供参考").performScrollTo().assertIsDisplayed()
    }

    @Test fun relaxationEmptyStateKeepsStopAndEmergencyHelp() {
        compose.setContent {
            PillboxTheme {
                HealthKnowledgeDialog(HealthTopic.RELAX, LocalDate.parse("2027-12-31"), onDismiss = {})
            }
        }
        compose.onNodeWithText("练习完全自愿，可以随时停止。不替代专业心理或医疗帮助。")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("暂无可展示的建议").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("若担心自己即将伤害自己", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("按自己的节奏呼吸").assertDoesNotExist()
        compose.onNodeWithText("返回原页面").assertHeightIsAtLeast(48.dp)
    }

    @Test fun medicationEmptyStateHasFixedWarningAndNoDrugAdvice() {
        compose.setContent {
            PillboxTheme {
                HealthKnowledgeDialog(HealthTopic.MEDICATION, LocalDate.parse("2026-12-30"), onDismiss = {})
            }
        }
        compose.onNodeWithText("用药请遵医嘱及随药说明书，不要依据本应用自行调整药量。")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("暂无可展示的建议").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("尚未记录，先核实").assertDoesNotExist()
        compose.onNodeWithText("返回原页面").assertHeightIsAtLeast(48.dp)
    }
}
