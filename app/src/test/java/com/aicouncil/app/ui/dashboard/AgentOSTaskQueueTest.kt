package com.aicouncil.app.ui.dashboard

import com.aicouncil.app.ui.dashboard.AgentOSWorkspaceStore.TaskItem
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentOSTaskQueueTest {
    private fun task(
        id: String,
        priority: String = "Normal",
        status: String = "Queued",
        title: String = id,
        prompt: String = "",
        updatedAt: Long = 1L
    ) = TaskItem(
        id = id,
        title = title,
        prompt = prompt,
        agentId = "general",
        priority = priority,
        mode = 3,
        status = status,
        createdAt = updatedAt,
        updatedAt = updatedAt,
        result = "",
        runCount = 0
    )

    @Test
    fun prioritizesUrgentTasksBeforeLowerPriorityTasks() {
        val tasks = listOf(
            task("low", priority = "Low", updatedAt = 300L),
            task("normal", priority = "Normal", updatedAt = 200L),
            task("high", priority = "High", updatedAt = 100L),
            task("urgent", priority = "Urgent", updatedAt = 50L)
        )

        assertEquals(
            listOf("urgent", "high", "normal", "low"),
            AgentOSTaskQueue.filterAndSort(tasks, "", "all").map { it.id }
        )
    }

    @Test
    fun queueFilterIncludesPausedTasksAndExcludesRunningTasks() {
        val tasks = listOf(
            task("queued", status = "Queued"),
            task("paused", status = "Paused"),
            task("running", status = "Running"),
            task("done", status = "Completed")
        )

        assertEquals(
            listOf("paused", "queued"),
            AgentOSTaskQueue.filterAndSort(tasks, "", "queue").map { it.id }
        )
    }

    @Test
    fun searchMatchesTaskTitlePromptAndIdWithoutCaseSensitivity() {
        val tasks = listOf(
            task("task-1", title = "Смета гаража", prompt = "Рассчитать материалы"),
            task("task-2", title = "Общий анализ", prompt = "Compare LiFePO4 cells")
        )

        assertEquals(listOf("task-2"), AgentOSTaskQueue.filterAndSort(tasks, "lifepo4", "all").map { it.id })
        assertEquals(listOf("task-1"), AgentOSTaskQueue.filterAndSort(tasks, "TASK-1", "all").map { it.id })
    }

    @Test
    fun countForFilterUsesSameRulesAsVisibleList() {
        val tasks = listOf(
            task("queued", status = "Queued"),
            task("paused", status = "Paused"),
            task("failed", status = "Failed")
        )

        assertEquals(2, AgentOSTaskQueue.countForFilter(tasks, "queue"))
        assertEquals(3, AgentOSTaskQueue.countForFilter(tasks, "all"))
    }
}
