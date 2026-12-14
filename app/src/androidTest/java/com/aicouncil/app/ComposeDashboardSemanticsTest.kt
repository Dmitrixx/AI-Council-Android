package com.aicouncil.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aicouncil.app.ui.dashboard.ComposeDashboardActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposeDashboardSemanticsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComposeDashboardActivity>()

    @Test
    fun workspaceStartsWithReferenceStyleDashboard() {
        composeRule.onNodeWithText("AI COUNCIL").assertIsDisplayed()
        composeRule.onNodeWithText("Командный центр").assertIsDisplayed()
        composeRule.onNodeWithText("WORKFLOW · AI COUNCIL").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.pipeline").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.tab.dashboard").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.tab.task").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.tab.council").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.tab.agent").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.tab.integrations").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.integrations").assertIsDisplayed()
    }

    @Test
    fun workflowButtonOpensTheExistingTaskEditor() {
        composeRule.onNodeWithTag("workspace.pipeline.start").performClick()
        composeRule.onNodeWithText("Рабочее пространство").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.taskInput").assertIsDisplayed()
    }

    @Test
    fun taskTabPreservesTaskEditorAndAnalysisControls() {
        composeRule.onNodeWithTag("workspace.tab.task").performClick()
        composeRule.onNodeWithText("Рабочее пространство").assertIsDisplayed()
        composeRule.onNodeWithText("ВАША ЗАДАЧА").assertIsDisplayed()
        composeRule.onNodeWithText("РЕЖИМ АНАЛИЗА").assertIsDisplayed()
        composeRule.onNodeWithText("＋ Материалы").assertIsDisplayed()
        composeRule.onNodeWithText("Веб-поиск").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.taskInput").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace.run").assertIsNotEnabled()
        composeRule.onNodeWithText("Состав команды").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Запустить совет  →").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun fiveAnalysisModesAreVisible() {
        composeRule.onNodeWithTag("workspace.tab.task").performClick()
        (0..4).forEach { index ->
            composeRule.onNodeWithTag("workspace.mode.$index")
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun integrationsTabShowsRealProviderSlotsAndConfigurationAction() {
        composeRule.onNodeWithTag("workspace.tab.integrations").performClick()
        composeRule.onNodeWithText("Подключения").assertIsDisplayed()
        composeRule.onNodeWithText("Основной эксперт").assertIsDisplayed()
        composeRule.onNodeWithText("Координатор").assertIsDisplayed()
        composeRule.onNodeWithText("Настроить API-подключения  →")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
