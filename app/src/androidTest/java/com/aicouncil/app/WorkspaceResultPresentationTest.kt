package com.aicouncil.app

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aicouncil.app.ui.dashboard.ComposeDashboardActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceResultPresentationTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun preferences() =
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("settings", 0)

    @Test
    fun rendersMostRecentCouncilResultFromLocalSnapshot() {
        val prefs = preferences()
        prefs.edit().clear()
            .putString("workspaceLatestTask", "Сравни два варианта решения")
            .putString("workspaceLatestResult", "Итоговый вывод: первый вариант надёжнее при заданных ограничениях.")
            .putInt("workspaceLatestMode", 1)
            .putLong("workspaceLatestTime", 1765681200000L)
            .putBoolean("workspaceLatestFailed", false)
            .putBoolean("workspaceLatestInterrupted", false)
            .putBoolean("workspaceLatestTruncated", false)
            .commit()

        val scenario = ActivityScenario.launch(ComposeDashboardActivity::class.java)
        try {
            composeRule.onNodeWithTag("workspace.latestResult").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Последний результат").assertIsDisplayed()
            composeRule.onNodeWithText("Ответ готов").assertIsDisplayed()
            composeRule.onNodeWithText(
                "Итоговый вывод: первый вариант надёжнее при заданных ограничениях."
            ).assertIsDisplayed()
            composeRule.onNodeWithTag("workspace.latestResult.details").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Сравни два варианта решения").assertIsDisplayed()
        } finally {
            scenario.close()
        }
    }

    @Test
    fun showsInterruptedAndTruncatedResultStates() {
        val prefs = preferences()
        prefs.edit().clear()
            .putString("workspaceLatestTask", "Незавершённая задача")
            .putString("workspaceLatestResult", "Сохранённый частичный ответ")
            .putInt("workspaceLatestMode", 3)
            .putLong("workspaceLatestTime", 1765681200000L)
            .putBoolean("workspaceLatestFailed", true)
            .putBoolean("workspaceLatestInterrupted", true)
            .putBoolean("workspaceLatestTruncated", true)
            .commit()

        val scenario = ActivityScenario.launch(ComposeDashboardActivity::class.java)
        try {
            composeRule.onNodeWithTag("workspace.latestResult").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Остановлено · частичный ответ сохранён").assertIsDisplayed()
            composeRule.onNodeWithText("Краткая копия результата ограничена по размеру. Полный текст сохранён в истории.")
                .assertIsDisplayed()
            composeRule.onNodeWithText("Копировать фрагмент").performScrollTo().assertIsDisplayed()
        } finally {
            scenario.close()
        }
    }
}
