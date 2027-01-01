package com.pillbox.app.navigation

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.PillboxStore
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.PeriodStore
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HealthStorageFlowTest {
    @get:Rule val compose = createComposeRule()
    private val clock = FixedClock(SampleData.at(2026, 12, 7, 10, 0), ZoneId.of("Asia/Shanghai"))
    private val history = SampleData.boardA().let { PillboxRecords(listOf(it), it.id) }
    private val pills = object : PillboxStore {
        override val storageState = MutableStateFlow(StorageState.LOAD_FAILED)
        override val records = MutableStateFlow(PillboxRecords())
        override fun retry() {
            if (!isLoaded) records.value = history
            storageState.value = StorageState.SAVED
        }
        override fun save(records: PillboxRecords): Boolean {
            this.records.value = records
            storageState.value = StorageState.SAVE_FAILED
            return true
        }
    }
    private val periods = object : PeriodStore {
        override val storageState = MutableStateFlow(StorageState.LOAD_FAILED)
        override val records = MutableStateFlow(PeriodRecords())
        override fun retry() { storageState.value = StorageState.SAVED }
        override fun save(records: PeriodRecords): Boolean {
            this.records.value = records
            storageState.value = StorageState.SAVE_FAILED
            return true
        }
    }

    @Test
    fun recoverIndependentlyWithoutEmptyHistoryOrUnconfirmedEstimates() {
        launch()
        absent("创建药板")
        absent("暂无出血记录")
        show("本次 25 分钟")
        show("开始专注")
        show("重试经期").assertHeightIsAtLeast(48.dp).performClick()
        show("暂无出血记录")
        open(PillboxTab.PERIOD)
        show("经期或药盒记录暂时无法读取，恢复后会重新估算。")
        show("重试药盒").assertHeightIsAtLeast(48.dp).performClick()
        show("服药期间暂不估算。")
        open(PillboxTab.TODAY)
        show("第 13 粒 · 活性片")
        absent("重试药盒")
    }

    @Test
    fun failedWritesRemainVisibleAcrossTabsAndRetryOnlyTheRequestedModule() {
        pills.retry()
        periods.retry()
        launch()
        show("标记已服用").performClick()
        show("药盒变更尚未保存，退出后可能丢失。")
        open(PillboxTab.PERIOD)
        show("记症状").performClick()
        show("无痛经").performClick()
        compose.onNodeWithContentDescription("关闭状态快记").performClick()
        show("经期变更尚未保存，退出后可能丢失。")
        open(PillboxTab.TODAY)
        show("重试经期").performClick()
        absent("重试经期")
        show("重试药盒")
        open(PillboxTab.MEDBOX)
        show("重试药盒").performClick()
        absent("重试药盒")
        open(PillboxTab.TODAY)
        show("已服用")
        show("10:00")
        assertEquals(clock.today(), pills.records.value.logs.single().date)
        assertEquals(clock.today(), periods.records.value.symptoms.single().date)
    }

    @Test
    fun symptomSheetCanRetryPendingRecordsWithoutTogglingTheChoice() {
        pills.retry()
        periods.retry()
        launch()
        open(PillboxTab.PERIOD)
        show("记症状").performClick()
        show("无痛经").performClick()
        compose.onNodeWithText("记录尚未保存，退出后可能丢失。").assertIsDisplayed()
        compose.onNodeWithText("无痛经已保存").assertDoesNotExist()
        captureHealthScreenshot("symptom-save-failed")
        compose.onNodeWithText("重试保存").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        absent("重试保存")
        show("无痛经").assertIsSelected()
        compose.onNodeWithText("无痛经已保存").assertIsDisplayed()
        assertEquals(StorageState.SAVED, periods.storageState.value)
        assertEquals(clock.today(), periods.records.value.symptoms.single().date)
    }

    @Test
    fun retryingAnOldBoardSaveKeepsItsOriginalDateAndSingleLog() {
        pills.retry()
        periods.retry()
        val old = SampleData.boardA().copy(startDate = clock.today().minusDays(28))
        val current = old.copy(id = "next-board", startDate = clock.today())
        pills.records.value = PillboxRecords(listOf(old, current), current.id)
        launch()
        compose.onNodeWithContentDescription("快速记录").performClick()
        compose.onNodeWithText("补记服药").performClick()
        compose.onNodeWithText("查看药盒").performClick()
        compose.onNodeWithText("补记服药").performClick()
        show("实际服用时间").performTextReplacement("17:06")
        compose.onNodeWithText("保存记录").performClick()
        show("记录尚未保存，退出后可能丢失。")
        val log = pills.records.value.logs.single()
        assertEquals(old.id, log.boardId)
        assertEquals(old.endDate, log.date)
        show("重试保存").performClick()
        absent("重试保存")
        assertEquals(StorageState.SAVED, pills.storageState.value)
        assertEquals(log, pills.records.value.logs.single())
        assertEquals(current.id, pills.records.value.currentBoardId)
    }

    @Test
    fun notificationDateSurvivesFailedReadAndRetry() {
        launch(notification = true)
        absent("建立药板")
        show("重试药盒").performClick()
        compose.onNodeWithText("计划日期 2026-12-07").assertIsDisplayed()
        compose.onNodeWithText("第 13 粒 · 活性片").assertIsDisplayed()
        assertEquals(history, pills.records.value)
        compose.onNodeWithText("标记已服用").performClick()
        show("记录尚未保存，退出后可能丢失。")
        show("重试保存").performClick()
        absent("重试保存")
        assertEquals(clock.today(), pills.records.value.logs.single().date)
    }

    private fun launch(notification: Boolean = false) {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val medbox = PillboxService(clock, pills)
        val period = PeriodService(clock, periods, medication = medbox)
        val focus = FocusService(clock, InMemoryFocusStore())
        compose.setContent {
            PillboxTheme {
                PillboxApp(
                    app.storage, medbox, period, focus, clock,
                    pendingDate = if (notification) clock.today() else null,
                )
            }
        }
    }

    private fun open(tab: PillboxTab) {
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
    }

    private fun show(label: String) = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
    private fun absent(label: String) = compose.onNodeWithText(label).assertDoesNotExist()
}
