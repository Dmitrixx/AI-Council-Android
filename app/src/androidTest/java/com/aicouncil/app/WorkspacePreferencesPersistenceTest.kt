package com.aicouncil.app

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aicouncil.app.ui.dashboard.ComposeDashboardActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspacePreferencesPersistenceTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun preferences() =
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("settings", 0)

    private fun openTaskTab() {
        composeRule.onNodeWithTag("workspace.tab.task").performClick()
    }

    @Test
    fun restoresDraftModeAndEnforcesStrictLocalSearchPrivacy() {
        val prefs = preferences()
        prefs.edit().clear()
            .putString("draftPrompt", "Ранее сохранённая задача")
            .putString("draftMode", "4")
            .putBoolean("webSearchEnabled", true)
            .putBoolean("localOnlyMode", true)
            .putString("appTheme", "light")
            .commit()

        val scenario = ActivityScenario.launch(ComposeDashboardActivity::class.java)
        try {
            openTaskTab()
            composeRule.onNodeWithTag("workspace.taskInput")
                .assertTextContains("Ранее сохранённая задача")
            composeRule.onNodeWithTag("workspace.mode.4").assertIsSelected()
            composeRule.onNodeWithTag("workspace.webSearch").assertIsNotEnabled()
            composeRule.onNodeWithText("Заблокирован локальным режимом").assertIsDisplayed()
        } finally {
            scenario.close()
        }
    }

    @Test
    fun acceptsLegacyIntegerDraftMode() {
        val prefs = preferences()
        prefs.edit().clear()
            .putInt("draftMode", 2)
            .putBoolean("localOnlyMode", false)
            .commit()

        val scenario = ActivityScenario.launch(ComposeDashboardActivity::class.java)
        try {
            openTaskTab()
            composeRule.onNodeWithTag("workspace.mode.2").assertIsSelected()
        } finally {
            scenario.close()
        }
    }

    @Test
    fun persistsEditedDraftSelectedModeAndSearchPreference() {
        val prefs = preferences()
        prefs.edit().clear()
            .putInt("mode", 1)
            .putBoolean("localOnlyMode", false)
            .putBoolean("webSearchEnabled", false)
            .commit()

        val scenario = ActivityScenario.launch(ComposeDashboardActivity::class.java)
        try {
            openTaskTab()
            composeRule.onNodeWithTag("workspace.taskInput")
                .performTextInput("Новая задача из Compose")
            composeRule.onNodeWithTag("workspace.mode.3").performClick()
            composeRule.onNodeWithTag("workspace.webSearch").performClick()

            composeRule.waitUntil(2500L) {
                prefs.getString("draftPrompt", "") == "Новая задача из Compose" &&
                    prefs.getInt("mode", -1) == 3 &&
                    prefs.getBoolean("webSearchEnabled", false)
            }

            assertEquals("Новая задача из Compose", prefs.getString("draftPrompt", ""))
            assertEquals(3, prefs.getInt("mode", -1))
            assertTrue(prefs.getBoolean("webSearchEnabled", false))
        } finally {
            scenario.close()
        }
    }
}
