package com.aicouncil.app

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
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
class WorkspaceResultPresentationTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun preferences() =
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("settings", 0)

    private fun structuredReport() = """
        ✦ ИИ №1 · Основной эксперт

        Первый эксперт рекомендует вариант А. Он совпадает с исходными ограничениями.

        ────────────────────

        ✦ ИИ №2 · Независимый эксперт

        Независимый эксперт проверил расчёт и подтвердил ключевые предположения.

        ────────────────────

        ✦ ИИ №3 · Аудитор доказательств

        Аудитор отмечает один неизвестный фактор, который нужно проверить.

        ────────────────────

        🏁 ИТОГ КООРДИНАТОРА

        Итоговый вывод: вариант А надёжнее при заданных ограничениях.
    """.trimIndent()

    @Test
    fun rendersLatestResultAndStructuredCouncilRoles() {
        val prefs = preferences()
        prefs.edit().clear()
            .putString("workspaceLatestTask", "Сравни два варианта решения")
            .putString("workspaceLatestResult", structuredReport())
            .putInt("workspaceLatestMode", 1)
            .putLong("workspaceLatestTime", 1765681200000L)
            .putBoolean("workspaceLatestFailed", false)
            .putBoolean("workspaceLatestInterrupted", false)
            .putBoolean("workspaceLatestTruncated", false)
            .putString("workspaceLatestDurations", "[1200,900,1100,1500]")
            .commit()

        val scenario = ActivityScenario.launch(ComposeDashboardActivity::class.java)
        try {
            composeRule.onNodeWithTag("workspace.tab.council").performClick()
            composeRule.onNodeWithTag("workspace.latestResult").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Последний результат").assertIsDisplayed()
            composeRule.onNodeWithText("Ответ готов").assertIsDisplayed()
            composeRule.onNodeWithText("Сравни два варианта решения").assertIsDisplayed()

            composeRule.onNodeWithTag("workspace.latestResult.expertsToggle")
                .performScrollTo()
                .performClick()

            composeRule.onNodeWithTag("workspace.latestResult.expert.0").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("workspace.latestResult.expert.1").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("workspace.latestResult.expert.2").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("workspace.latestResult.coordinator").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Основной эксперт").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Независимый эксперт").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Аудитор доказательств").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Координатор").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("1.2 с").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("1.5 с").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("workspace.latestResult.continue").performScrollTo().assertIsDisplayed()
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
            composeRule.onNodeWithTag("workspace.tab.council").performClick()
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
