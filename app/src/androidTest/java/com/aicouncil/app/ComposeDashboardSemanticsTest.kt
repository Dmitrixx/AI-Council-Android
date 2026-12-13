package com.aicouncil.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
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
    fun dashboardExposesMainRoutesAndCouncilRoles() {
        composeRule.onNodeWithText("Ваш ИИ-штаб").assertIsDisplayed()
        composeRule.onNodeWithText("Состав совета").assertIsDisplayed()
        composeRule.onNodeWithText("Работа с материалами").assertIsDisplayed()
        composeRule.onNodeWithText("Перейти к задаче").assertIsDisplayed()
        composeRule.onNodeWithText("Агент").assertIsDisplayed()
    }
}
