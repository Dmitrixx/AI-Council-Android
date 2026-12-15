package com.aicouncil.app.ui.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentOSTeamPresetsTest {
    @Test
    fun catalogHasFourUniqueDemoTeams() {
        val presets = AgentOSTeamPresets.all
        assertEquals(4, presets.size)
        assertEquals(4, presets.map { it.id }.toSet().size)
        assertTrue(presets.all { it.name.isNotBlank() && it.description.isNotBlank() })
    }

    @Test
    fun everyTeamMapsThreeExpertsAndCoordinatorToTheFourCouncilSlots() {
        AgentOSTeamPresets.all.forEach { preset ->
            assertEquals(listOf(1, 2, 3, 4), preset.roles.map { it.providerSlot }.sorted())
            assertTrue(preset.roles.all { it.title.isNotBlank() && it.responsibility.isNotBlank() })
            assertEquals(AgentOSTeamPresets.DEEP_ANALYSIS_MODE, preset.mode)
            assertEquals(7, preset.maxModelCalls)
            assertEquals(4, preset.roles.size)
        }
    }

    @Test
    fun generatedPromptContainsTheFourAssignmentsAndTheUserTask() {
        val task = "Проверить учебный сценарий"
        AgentOSTeamPresets.all.forEach { preset ->
            val prompt = preset.buildPrompt(task)
            preset.roles.forEach { role ->
                assertTrue(prompt.contains("ИИ №${role.providerSlot}"))
                assertTrue(prompt.contains(role.title))
                assertTrue(prompt.contains(role.responsibility))
            }
            assertTrue(prompt.contains(task))
            assertTrue(prompt.contains("координатор", ignoreCase = true))
        }
    }

    @Test
    fun eachTeamCreatesASeparateTemporarySystemRoleForEachCouncilSlot() {
        AgentOSTeamPresets.all.forEach { preset ->
            (1..4).forEach { slot ->
                val override = preset.buildRoleOverride(slot)
                assertTrue(override.contains("ИИ №$slot"))
                assertTrue(override.contains(preset.roles.single { it.providerSlot == slot }.title))
                assertTrue(override.contains("ВРЕМЕННАЯ РОЛЬ"))
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownProviderSlotIsRejected() {
        AgentOSTeamPresets.all.first().buildRoleOverride(5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankTaskIsRejected() {
        AgentOSTeamPresets.all.first().buildPrompt("   ")
    }

    @Test
    fun researchTeamEnablesWebSearchButLocalEngineeringDemosDoNot() {
        val byId = AgentOSTeamPresets.all.associateBy { it.id }
        assertTrue(byId.getValue("research_review").webSearch)
        assertFalse(byId.getValue("android_build").webSearch)
        assertFalse(byId.getValue("incident_diagnostics").webSearch)
        assertFalse(byId.getValue("decision_matrix").webSearch)
    }
}
