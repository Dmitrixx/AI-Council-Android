package com.aicouncil.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aicouncil.app.ui.dashboard.AgentOSWorkspaceActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AgentOSLauncherTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<AgentOSWorkspaceActivity>()

    @Test
    fun startsOnAgentOSHomeWithUnifiedNavigation() {
        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Tasks").assertIsDisplayed()
        composeRule.onNodeWithText("Workflows").assertIsDisplayed()
        composeRule.onNodeWithText("Agents").assertIsDisplayed()
        composeRule.onNodeWithText("Integrations").assertIsDisplayed()
        composeRule.onNodeWithText("AGENT RUNTIME").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Цель → план → инструменты → проверка → результат").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun providerSettingsOpenInsideAgentOSWorkspace() {
        composeRule.onNodeWithText("Integrations").performClick()
        composeRule.onNodeWithText("Настроить AI-провайдеры").performScrollTo().performClick()
        composeRule.onNodeWithText("AI-провайдеры").assertIsDisplayed()
        composeRule.onNodeWithText("Слот 1 · Основной эксперт").assertIsDisplayed()
    }

    @Test
    fun agentAndMcpSettingsOpenInsideAgentOSWorkspace() {
        composeRule.onNodeWithText("Integrations").performClick()
        composeRule.onNodeWithText("Настройки MCP и резервной модели").performScrollTo().performClick()
        composeRule.onNodeWithText("Резервная модель и MCP").assertIsDisplayed()
        composeRule.onNodeWithText("MCP endpoint").assertIsDisplayed()
    }
}
