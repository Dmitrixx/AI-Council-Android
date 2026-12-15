package com.aicouncil.app.ui.dashboard

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Durable local workspace state. API credentials remain in AI Council's encrypted settings. */
object AgentOSWorkspaceStore {
    private const val PREFS = "agentos_workspace_v1"
    private const val TASKS = "tasks_v1"
    private const val NODES = "pipeline_nodes_v1"
    private const val PROFILES = "agent_profiles_v1"
    private const val INTEGRATIONS = "custom_integrations_v1"
    private const val NOTIFICATIONS = "notifications_v1"
    private const val RUNS = "runs_v1"
    private const val CONSOLE = "console_v1"
    private const val ACTIVE_TASK_ID = "active_task_id"
    private const val ACTIVE_RUN_ID = "active_run_id"
    private const val ACTIVE_RUN_STARTED = "active_run_started"
    private const val ACTIVE_RUN_ROUTE = "active_run_route"
    private const val ACTIVE_STAGE = "active_stage"
    private const val SERVER_INITIALIZED = "server_initialized"
    private const val SERVER_PORT = "server_port"
    private const val SERVER_TOKEN = "server_token"
    private const val DEFAULT_AGENT = "default_agent"

    private val eventRevision = AtomicLong(0L)
    private val _events = MutableSharedFlow<Long>(extraBufferCapacity = 64)
    @JvmStatic val events: SharedFlow<Long> = _events.asSharedFlow()

    @JvmStatic fun notifyChanged() {
        _events.tryEmit(eventRevision.incrementAndGet())
    }
    private const val MAX_TASKS = 100
    private const val MAX_RUNS = 30
    private const val MAX_NOTIFICATIONS = 50
    private const val MAX_CONSOLE = 250

    data class TaskItem(
        val id: String, val title: String, val prompt: String, val agentId: String,
        val priority: String, val mode: Int, val status: String, val createdAt: Long,
        val updatedAt: Long, val result: String, val runCount: Int
    )
    data class PipelineNode(
        val id: String, val code: String, val name: String, val type: String,
        val stage: String, val status: String, val tag: String, val enabled: Boolean,
        val payload: String, val order: Int
    )
    data class AgentProfile(
        val id: String, val name: String, val description: String, val systemPrompt: String,
        val modelOverride: String, val temperature: Float, val enabled: Boolean
    )
    data class CustomIntegration(
        val id: String, val name: String, val url: String, val enabled: Boolean,
        val createdAt: Long, val lastStatus: String, val lastLatencyMs: Long
    )
    data class Notice(val id: String, val title: String, val message: String, val at: Long, val unread: Boolean)
    data class RunRecord(
        val id: String, val taskId: String, val task: String, val route: String,
        val status: String, val startedAt: Long, val finishedAt: Long, val resultPreview: String
    )
    data class ConsoleEntry(val at: Long, val level: String, val message: String)

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun newId(prefix: String) = prefix + "-" + UUID.randomUUID().toString().take(8)

    private fun defaultNodes() = listOf(
        PipelineNode("trigger", "TRG-001", "Вход задачи", "Manual trigger", "Trigger", "Ready", "Active", true, """{"source":"manual_or_queue"}""", 0),
        PipelineNode("experts", "AGT-002", "Совет экспертов", "AI Council execution", "Agent", "Waiting", "Active", true, """{"mode":3,"experts":3}""", 1),
        PipelineNode("api", "API-003", "Поиск и инструменты", "Configured web search", "Api", "Waiting", "Standby", true, """{"uses_app_settings":true}""", 2),
        PipelineNode("audit", "CND-004", "Проверка и аудит", "Evidence audit", "Condition", "Waiting", "Active", true, """{"uses_council_audit":true}""", 3),
        PipelineNode("output", "OUT-005", "Итог координатора", "Coordinator output", "Output", "Waiting", "Active", true, """{"destination":"local_history"}""", 4)
    )

    private fun defaultProfiles() = listOf(
        AgentProfile("research", "Research Agent", "Поиск и сопоставление источников",
            "Ты — исследовательский агент AI Council. Собирай проверяемые данные, сравнивай источники, указывай дату и происхождение фактов. Не выдумывай источники и отделяй факты от предположений.", "", 0.25f, true),
        AgentProfile("analysis", "Data Analysis", "Расчёты, таблицы и причинный анализ",
            "Ты — аналитический агент AI Council. Проверяй исходные данные, единицы измерения и арифметику. Показывай допущения и воспроизводимые расчёты. Не подменяй отсутствующие данные догадками.", "", 0.15f, true),
        AgentProfile("security", "Security Auditor", "Проверка рисков и безопасных действий",
            "Ты — аудитор безопасности AI Council. Ищи уязвимости, побочные эффекты, утечки данных и необратимые действия. Не выполняй действия, требующие разрешения, без явного подтверждения пользователя.", "", 0.10f, true),
        AgentProfile("general", "General Agent", "Универсальный агент",
            "Ты — универсальный исполнитель AI Council. Разбей задачу на шаги, используй инструменты только при необходимости, не выдумывай результаты и явно указывай ограничения.", "", 0.30f, true)
    )

    @JvmStatic fun getTasks(context: Context): List<TaskItem> {
        return try {
            val a = JSONArray(prefs(context).getString(TASKS, "[]") ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                TaskItem(o.optString("id"), o.optString("title"), o.optString("prompt"),
                    o.optString("agentId", "general"), o.optString("priority", "Normal"),
                    o.optInt("mode", 3), o.optString("status", "Queued"), o.optLong("createdAt"),
                    o.optLong("updatedAt"), o.optString("result"), o.optInt("runCount"))
            }.sortedByDescending { it.createdAt }
        } catch (_: Exception) { emptyList() }
    }

    @JvmStatic @Synchronized fun addTask(
        context: Context, title: String, prompt: String, agentId: String = "general",
        priority: String = "Normal", mode: Int = 3
    ): String {
        val clean = prompt.trim().take(100000)
        require(clean.isNotEmpty()) { "Task prompt must not be empty" }
        val now = System.currentTimeMillis()
        val task = TaskItem(newId("task"), title.trim().ifEmpty { clean.take(70) }.take(120),
            clean, agentId, priority.takeIf { it in listOf("Low", "Normal", "High", "Urgent") } ?: "Normal",
            mode.coerceIn(0, 4), "Queued", now, now, "", 0)
        saveTasks(context, (listOf(task) + getTasks(context)).take(MAX_TASKS))
        addNotice(context, "Задача добавлена", task.title)
        appendConsole(context, "INFO", "Task \${task.id} added to local queue")
        return task.id
    }

    @JvmStatic fun getTask(context: Context, taskId: String): TaskItem? = getTasks(context).firstOrNull { it.id == taskId }
    @JvmStatic @Synchronized fun setTaskStatus(context: Context, taskId: String, status: String) {
        updateTask(context, taskId) { it.copy(status = status, updatedAt = System.currentTimeMillis()) }
    }
    @JvmStatic @Synchronized fun updateTaskResult(context: Context, taskId: String, status: String, result: String) {
        val allowed = status in listOf("Queued", "Running", "Paused", "Completed", "Failed")
        require(allowed) { "Unsupported task status" }
        updateTask(context, taskId) {
            it.copy(status = status, result = result.take(12000), updatedAt = System.currentTimeMillis())
        }
    }

    @JvmStatic @Synchronized fun deleteTask(context: Context, taskId: String) {
        saveTasks(context, getTasks(context).filterNot { it.id == taskId })
        appendConsole(context, "INFO", "Task $taskId removed")
    }
    @JvmStatic @Synchronized fun updateTask(context: Context, taskId: String, transform: (TaskItem) -> TaskItem) {
        saveTasks(context, getTasks(context).map { if (it.id == taskId) transform(it) else it })
    }
    @Synchronized private fun saveTasks(context: Context, items: List<TaskItem>) {
        val a = JSONArray()
        items.take(MAX_TASKS).forEach { t -> a.put(JSONObject().apply {
            put("id", t.id); put("title", t.title); put("prompt", t.prompt); put("agentId", t.agentId)
            put("priority", t.priority); put("mode", t.mode); put("status", t.status)
            put("createdAt", t.createdAt); put("updatedAt", t.updatedAt)
            put("result", t.result.take(12000)); put("runCount", t.runCount)
        }) }
        prefs(context).edit().putString(TASKS, a.toString()).apply()
        notifyChanged()
    }

    @JvmStatic fun getNodes(context: Context): List<PipelineNode> {
        val raw = prefs(context).getString(NODES, null)
        if (raw.isNullOrBlank()) return defaultNodes().also { saveNodes(context, it) }
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                PipelineNode(o.optString("id"), o.optString("code"), o.optString("name"), o.optString("type"),
                    o.optString("stage"), o.optString("status", "Waiting"), o.optString("tag", "Active"),
                    o.optBoolean("enabled", true), o.optString("payload", "{}"), o.optInt("order", i))
            }.sortedBy { it.order }.ifEmpty { defaultNodes() }
        } catch (_: Exception) { defaultNodes() }
    }
    @JvmStatic fun saveNodes(context: Context, nodes: List<PipelineNode>) {
        val a = JSONArray()
        nodes.sortedBy { it.order }.take(40).forEachIndexed { i, n -> a.put(JSONObject().apply {
            put("id", n.id); put("code", n.code); put("name", n.name); put("type", n.type)
            put("stage", n.stage); put("status", n.status); put("tag", n.tag)
            put("enabled", n.enabled); put("payload", n.payload.take(12000)); put("order", i)
        }) }
        prefs(context).edit().putString(NODES, a.toString()).apply()
        notifyChanged()
    }

    @JvmStatic fun getProfiles(context: Context): List<AgentProfile> {
        val raw = prefs(context).getString(PROFILES, null)
        if (raw.isNullOrBlank()) return defaultProfiles().also { saveProfiles(context, it) }
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                AgentProfile(o.optString("id"), o.optString("name"), o.optString("description"),
                    o.optString("systemPrompt"), o.optString("modelOverride"),
                    o.optDouble("temperature", 0.2).toFloat().coerceIn(0f, 2f), o.optBoolean("enabled", true))
            }.ifEmpty { defaultProfiles() }
        } catch (_: Exception) { defaultProfiles() }
    }
    @JvmStatic fun getProfile(context: Context, id: String): AgentProfile? = getProfiles(context).firstOrNull { it.id == id }
    @JvmStatic fun saveProfile(context: Context, profile: AgentProfile) {
        val all = getProfiles(context).toMutableList()
        val i = all.indexOfFirst { it.id == profile.id }
        if (i >= 0) all[i] = profile else all.add(profile)
        saveProfiles(context, all)
    }
    private fun saveProfiles(context: Context, items: List<AgentProfile>) {
        val a = JSONArray()
        items.take(12).forEach { p -> a.put(JSONObject().apply {
            put("id", p.id); put("name", p.name.take(80)); put("description", p.description.take(240))
            put("systemPrompt", p.systemPrompt.take(8000)); put("modelOverride", p.modelOverride.take(160))
            put("temperature", p.temperature.coerceIn(0f, 2f).toDouble()); put("enabled", p.enabled)
        }) }
        prefs(context).edit().putString(PROFILES, a.toString()).apply()
        notifyChanged()
    }
    @JvmStatic fun getDefaultAgent(context: Context): String = prefs(context).getString(DEFAULT_AGENT, "general") ?: "general"
    @JvmStatic fun setDefaultAgent(context: Context, id: String) {
        prefs(context).edit().putString(DEFAULT_AGENT, id).apply()
        notifyChanged()
    }

    @JvmStatic fun getIntegrations(context: Context): List<CustomIntegration> {
        return try {
            val a = JSONArray(prefs(context).getString(INTEGRATIONS, "[]") ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                CustomIntegration(o.optString("id"), o.optString("name"), o.optString("url"),
                    o.optBoolean("enabled", true), o.optLong("createdAt"), o.optString("lastStatus", "Not tested"),
                    o.optLong("lastLatencyMs", -1L))
            }
        } catch (_: Exception) { emptyList() }
    }
    @JvmStatic fun addIntegration(context: Context, name: String, url: String): String {
        val uri = java.net.URI(url.trim())
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()) { "Use an HTTPS webhook URL" }
        val item = CustomIntegration(newId("hook"), name.trim().take(80), uri.toASCIIString(),
            true, System.currentTimeMillis(), "Not tested", -1L)
        saveIntegrations(context, getIntegrations(context) + item)
        addNotice(context, "Webhook добавлен", item.name)
        return item.id
    }
    @JvmStatic fun setIntegrationEnabled(context: Context, id: String, enabled: Boolean) {
        saveIntegrations(context, getIntegrations(context).map { if (it.id == id) it.copy(enabled = enabled) else it })
    }
    @JvmStatic fun updateIntegrationTest(context: Context, id: String, status: String, latencyMs: Long) {
        saveIntegrations(context, getIntegrations(context).map {
            if (it.id == id) it.copy(lastStatus = status.take(120), lastLatencyMs = latencyMs) else it
        })
        appendConsole(context, if (status.startsWith("HTTP 2")) "INFO" else "WARN",
            "Webhook $id test: $status (\${latencyMs}ms)")
    }
    @JvmStatic fun removeIntegration(context: Context, id: String) {
        saveIntegrations(context, getIntegrations(context).filterNot { it.id == id })
    }
    private fun saveIntegrations(context: Context, items: List<CustomIntegration>) {
        val a = JSONArray()
        items.take(40).forEach { item -> a.put(JSONObject().apply {
            put("id", item.id); put("name", item.name); put("url", item.url); put("enabled", item.enabled)
            put("createdAt", item.createdAt); put("lastStatus", item.lastStatus); put("lastLatencyMs", item.lastLatencyMs)
        }) }
        prefs(context).edit().putString(INTEGRATIONS, a.toString()).apply()
        notifyChanged()
    }

    @JvmStatic fun getNotifications(context: Context): List<Notice> {
        return try {
            val a = JSONArray(prefs(context).getString(NOTIFICATIONS, "[]") ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                Notice(o.optString("id"), o.optString("title"), o.optString("message"), o.optLong("at"), o.optBoolean("unread"))
            }.sortedByDescending { it.at }
        } catch (_: Exception) { emptyList() }
    }
    @JvmStatic fun addNotice(context: Context, title: String, message: String) {
        val items = (getNotifications(context) + Notice(newId("notice"), title.take(100), message.take(400),
            System.currentTimeMillis(), true)).take(MAX_NOTIFICATIONS)
        val a = JSONArray()
        items.forEach { n -> a.put(JSONObject().apply {
            put("id", n.id); put("title", n.title); put("message", n.message); put("at", n.at); put("unread", n.unread)
        }) }
        prefs(context).edit().putString(NOTIFICATIONS, a.toString()).apply()
        notifyChanged()
    }
    @JvmStatic fun markNotificationsRead(context: Context) {
        val a = JSONArray()
        getNotifications(context).forEach { n -> a.put(JSONObject().apply {
            put("id", n.id); put("title", n.title); put("message", n.message); put("at", n.at); put("unread", false)
        }) }
        prefs(context).edit().putString(NOTIFICATIONS, a.toString()).apply()
        notifyChanged()
    }
    @JvmStatic fun unreadCount(context: Context): Int = getNotifications(context).count { it.unread }

    @JvmStatic fun getRuns(context: Context): List<RunRecord> {
        return try {
            val a = JSONArray(prefs(context).getString(RUNS, "[]") ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                RunRecord(o.optString("id"), o.optString("taskId"), o.optString("task"), o.optString("route"),
                    o.optString("status"), o.optLong("startedAt"), o.optLong("finishedAt"), o.optString("resultPreview"))
            }.sortedByDescending { it.startedAt }
        } catch (_: Exception) { emptyList() }
    }
    @Synchronized private fun saveRuns(context: Context, items: List<RunRecord>) {
        val a = JSONArray()
        items.take(MAX_RUNS).forEach { r -> a.put(JSONObject().apply {
            put("id", r.id); put("taskId", r.taskId); put("task", r.task); put("route", r.route)
            put("status", r.status); put("startedAt", r.startedAt); put("finishedAt", r.finishedAt)
            put("resultPreview", r.resultPreview.take(1000))
        }) }
        prefs(context).edit().putString(RUNS, a.toString()).apply()
        notifyChanged()
    }

    @JvmStatic @Synchronized fun beginCouncilRun(context: Context, taskId: String, task: String) {
        beginRun(context, taskId, task, "council")
        saveNodes(context, getNodes(context).map { it.copy(status = when {
            !it.enabled -> "Skipped"; it.stage == "Trigger" -> "Running"; else -> "Waiting"
        }) })
        appendConsole(context, "INFO", "Council pipeline started for task $taskId")
    }
    @JvmStatic @Synchronized fun beginAgentRun(context: Context, taskId: String, task: String, profileName: String) {
        beginRun(context, taskId, task, "agent")
        appendConsole(context, "INFO", "Agent '$profileName' started for task $taskId")
    }
    @Synchronized private fun beginRun(context: Context, taskId: String, task: String, route: String) {
        val now = System.currentTimeMillis()
        val id = newId("run")
        prefs(context).edit().putString(ACTIVE_TASK_ID, taskId).putString(ACTIVE_RUN_ID, id)
            .putLong(ACTIVE_RUN_STARTED, now).putString(ACTIVE_RUN_ROUTE, route)
            .putString(ACTIVE_STAGE, "Trigger").apply()
        if (taskId.isNotBlank()) updateTask(context, taskId) {
            it.copy(status = "Running", updatedAt = now, runCount = it.runCount + 1)
        }
        saveRuns(context, listOf(RunRecord(id, taskId, task.take(500), route, "Running", now, 0L, "")) + getRuns(context))
        addNotice(context, "Запуск начат", task.take(120))
    }

    @JvmStatic fun onCouncilProgress(context: Context, message: String?, progress: Int) {
        if (activeRunRoute(context) != "council") return
        val msg = message?.lowercase().orEmpty()
        val stage = when {
            msg.contains("поиск открытых источников") -> "Api"
            msg.contains("координатор") || progress >= 78 -> "Output"
            msg.contains("аудит") || msg.contains("критик") || progress in 50..75 -> "Condition"
            msg.contains("этап 1") || msg.contains("эксперт") || progress in 1..49 -> "Agent"
            progress >= 100 -> "Output"
            else -> prefs(context).getString(ACTIVE_STAGE, "Agent") ?: "Agent"
        }
        prefs(context).edit().putString(ACTIVE_STAGE, stage).apply()
        val stages = listOf("Trigger", "Agent", "Api", "Condition", "Output")
        saveNodes(context, getNodes(context).map { n ->
            if (!n.enabled) n.copy(status = "Skipped") else {
                val idx = stages.indexOf(n.stage); val active = stages.indexOf(stage)
                n.copy(status = when { idx < active -> "Completed"; idx == active -> "Running"; else -> "Waiting" })
            }
        })
        if (!message.isNullOrBlank()) appendConsole(context, "INFO", message)
    }
    @JvmStatic fun onCouncilExpertState(context: Context, slot: Int, message: String) {
        if (activeRunRoute(context) != "council") return
        if (slot == 3 && message.contains("Работ", true)) {
            prefs(context).edit().putString(ACTIVE_STAGE, "Output").apply()
            saveNodes(context, getNodes(context).map { if (it.stage == "Output") it.copy(status = "Running") else it })
        }
        if (slot == 2 && message.contains("провер", true)) {
            prefs(context).edit().putString(ACTIVE_STAGE, "Condition").apply()
        }
    }
    @JvmStatic fun onAgentEvent(context: Context, level: String, message: String) {
        if (activeRunRoute(context) == "agent") appendConsole(context, level, message)
    }
    @JvmStatic @Synchronized fun finishCouncilRun(context: Context, task: String, result: String, failed: Boolean, interrupted: Boolean) {
        finishRun(context, task, result, failed, interrupted, "council")
    }
    @JvmStatic @Synchronized fun finishAgentRun(
        context: Context, taskId: String, task: String, result: String, error: String, interrupted: Boolean
    ) {
        val finalStatus = when {
            interrupted -> "Interrupted"
            error.isNotBlank() -> "Warning"
            else -> "Completed"
        }
        val now = System.currentTimeMillis()
        if (taskId.isNotBlank()) {
            // Update the matching legacy run record by task identity, not the single global
            // active pointer. WorkManager may finish several different tasks concurrently.
            saveRuns(context, getRuns(context).map { item ->
                if (item.taskId == taskId && item.route == "agent"
                        && item.status in setOf("Queued", "Running", "Paused")) {
                    item.copy(status = finalStatus, finishedAt = now,
                        resultPreview = (if (error.isNotBlank()) error else result).take(1000))
                } else item
            })
        }
        val p = prefs(context)
        val activeTaskId = p.getString(ACTIVE_TASK_ID, "").orEmpty()
        val activeRoute = p.getString(ACTIVE_RUN_ROUTE, "").orEmpty()
        if (activeRoute == "agent" && activeTaskId == taskId) {
            finishRun(context, task, if (error.isNotBlank()) error else result,
                error.isNotBlank(), interrupted, "agent")
        }
        if (taskId.isNotBlank()) updateTask(context, taskId) { item ->
            when {
                interrupted -> item.copy(status = "Paused", result = result.take(12000), updatedAt = now)
                error.isNotBlank() -> item.copy(status = "Failed", result = error.take(12000), updatedAt = now)
                else -> item.copy(status = "Completed", result = result.take(12000), updatedAt = now)
            }
        }
    }

    @JvmStatic @Synchronized fun queueAgentRun(context: Context, taskId: String) {
        if (taskId.isBlank()) return
        val now = System.currentTimeMillis()
        saveRuns(context, getRuns(context).map { item ->
            if (item.taskId == taskId && item.route == "agent"
                    && item.status in setOf("Running", "Paused")) {
                item.copy(status = "Queued", finishedAt = 0L, resultPreview = "")
            } else item
        })
        setTaskStatus(context, taskId, "Queued")
    }

    @JvmStatic @Synchronized fun resumeAgentRun(context: Context, taskId: String) {
        if (taskId.isNotBlank()) {
            saveRuns(context, getRuns(context).map { item ->
                if (item.taskId == taskId && item.route == "agent"
                    && item.status in setOf("Queued", "Paused")) {
                    item.copy(status = "Running", finishedAt = 0L, resultPreview = "")
                } else item
            })
            setTaskStatus(context, taskId, "Running")
        }
    }

    @JvmStatic @Synchronized fun pauseAgentRun(context: Context, taskId: String, reason: String) {
        val p = prefs(context)
        val activeTaskId = p.getString(ACTIVE_TASK_ID, "").orEmpty()
        val activeRoute = p.getString(ACTIVE_RUN_ROUTE, "").orEmpty()
        val now = System.currentTimeMillis()
        if (taskId.isNotBlank()) {
            saveRuns(context, getRuns(context).map { item ->
                if (item.taskId == taskId && item.route == "agent"
                        && item.status in setOf("Queued", "Running")) {
                    item.copy(status = "Paused", finishedAt = now, resultPreview = reason.take(1000))
                } else item
            })
        }
        if (activeRoute == "agent" && activeTaskId == taskId) {
            val runId = p.getString(ACTIVE_RUN_ID, "").orEmpty()
            p.edit().remove(ACTIVE_TASK_ID).remove(ACTIVE_RUN_ID).remove(ACTIVE_RUN_STARTED)
                .remove(ACTIVE_RUN_ROUTE).remove(ACTIVE_STAGE).apply()
            appendConsole(context, "WARN", "Agent $runId paused: ${reason.take(180)}")
        }
        if (taskId.isNotBlank()) setTaskStatus(context, taskId, "Paused")
    }

    /**
     * Recovers a run whose execution Activity was destroyed or whose process was restarted.
     * AgentOS is resumed only after the execution screen has left the foreground, so an
     * active persisted run at this point can no longer be assumed to be running.
     */
    @JvmStatic @Synchronized fun recoverInterruptedCouncilRun(context: Context): Boolean {
        if (activeRunRoute(context) != "council") return false
        return recoverInterruptedRun(context)
    }

    @JvmStatic @Synchronized fun recoverInterruptedRun(context: Context): Boolean {
        val p = prefs(context)
        val route = p.getString(ACTIVE_RUN_ROUTE, "").orEmpty()
        if (route != "council" && route != "agent") return false

        val runId = p.getString(ACTIVE_RUN_ID, "").orEmpty()
        val task = getRuns(context).firstOrNull { it.id == runId }?.task
            ?: "AgentOS task"
        val message = "Выполнение прервано: экран выполнения был закрыт или приложение восстановлено после остановки."
        finishRun(context, task, message, failed = false, interrupted = true, route = route)
        return true
    }

    @Synchronized private fun finishRun(context: Context, task: String, result: String, failed: Boolean, interrupted: Boolean, route: String) {
        val p = prefs(context)
        if (p.getString(ACTIVE_RUN_ROUTE, "") != route) return
        val taskId = p.getString(ACTIVE_TASK_ID, "") ?: ""
        val runId = p.getString(ACTIVE_RUN_ID, "") ?: ""
        val started = p.getLong(ACTIVE_RUN_STARTED, System.currentTimeMillis())
        val status = when { interrupted -> "Interrupted"; failed -> "Warning"; else -> "Completed" }
        saveRuns(context, getRuns(context).map { r ->
            if (r.id == runId) r.copy(status = status, finishedAt = System.currentTimeMillis(), resultPreview = result.take(1000)) else r
        })
        if (taskId.isNotBlank()) updateTask(context, taskId) { item ->
            when {
                interrupted -> item.copy(status = "Paused", result = result.take(12000), updatedAt = System.currentTimeMillis())
                failed -> item.copy(status = "Failed", result = result.take(12000), updatedAt = System.currentTimeMillis())
                else -> item.copy(status = "Completed", result = result.take(12000), updatedAt = System.currentTimeMillis())
            }
        }
        if (route == "council") saveNodes(context, getNodes(context).map { n ->
            when {
                !n.enabled -> n.copy(status = "Skipped")
                interrupted && n.status == "Running" -> n.copy(status = "Paused")
                failed && n.status == "Running" -> n.copy(status = "Warning")
                !failed && !interrupted -> n.copy(status = "Completed")
                else -> n
            }
        })
        p.edit().remove(ACTIVE_TASK_ID).remove(ACTIVE_RUN_ID).remove(ACTIVE_RUN_STARTED)
            .remove(ACTIVE_RUN_ROUTE).remove(ACTIVE_STAGE).apply()
        appendConsole(context, if (failed || interrupted) "WARN" else "INFO",
            "Run $runId finished: $status in \${System.currentTimeMillis() - started}ms")
        addNotice(context, if (interrupted) "Задача остановлена" else if (failed) "Задача завершилась с предупреждением" else "Задача выполнена",
            task.take(120))
    }
    @JvmStatic fun activeRunRoute(context: Context): String = prefs(context).getString(ACTIVE_RUN_ROUTE, "") ?: ""

    @JvmStatic fun appendConsole(context: Context, level: String, message: String) {
        val list = (getConsole(context) + ConsoleEntry(System.currentTimeMillis(), level.take(12), message.take(1000))).takeLast(MAX_CONSOLE)
        val a = JSONArray()
        list.forEach { e -> a.put(JSONObject().apply { put("at", e.at); put("level", e.level); put("message", e.message) }) }
        prefs(context).edit().putString(CONSOLE, a.toString()).apply()
        notifyChanged()
    }
    @JvmStatic fun getConsole(context: Context): List<ConsoleEntry> {
        return try {
            val a = JSONArray(prefs(context).getString(CONSOLE, "[]") ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                ConsoleEntry(o.optLong("at"), o.optString("level"), o.optString("message"))
            }
        } catch (_: Exception) { emptyList() }
    }
    @JvmStatic fun clearConsole(context: Context) {
        prefs(context).edit().remove(CONSOLE).apply()
        notifyChanged()
    }

    @JvmStatic fun serverInitialized(context: Context): Boolean = prefs(context).getBoolean(SERVER_INITIALIZED, false)
    @JvmStatic fun setServerInitialized(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(SERVER_INITIALIZED, value).apply()
        notifyChanged()
    }
    @JvmStatic fun getServerPort(context: Context): Int = prefs(context).getInt(SERVER_PORT, 8787).coerceIn(1024, 65535)
    @JvmStatic fun setServerPort(context: Context, port: Int) {
        prefs(context).edit().putInt(SERVER_PORT, port.coerceIn(1024, 65535)).apply()
        notifyChanged()
    }

    @JvmStatic fun getOrCreateServerToken(context: Context): String {
        val existing = prefs(context).getString(SERVER_TOKEN, "").orEmpty()
        if (existing.length == 32 && existing.all { it in "0123456789abcdef" }) return existing
        return rotateServerToken(context)
    }

    @JvmStatic fun rotateServerToken(context: Context): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        prefs(context).edit().putString(SERVER_TOKEN, token).apply()
        appendConsole(context, "SERVER", "Bearer token rotated")
        notifyChanged()
        return token
    }

    @JvmStatic fun markMcpConfigured(context: Context, url: String, count: Int) {
        prefs(context).edit().putString("mcp_last_url", url.take(500)).putInt("mcp_last_tool_count", count)
            .putLong("mcp_last_connected_at", System.currentTimeMillis()).apply()
        notifyChanged()
    }
    @JvmStatic fun getMcpSummary(context: Context): String {
        val p = prefs(context); val url = p.getString("mcp_last_url", "") ?: ""
        if (url.isBlank()) return "MCP не настроен"
        val count = p.getInt("mcp_last_tool_count", 0); val at = p.getLong("mcp_last_connected_at", 0L)
        val date = if (at > 0L) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(at)) else "без даты"
        return "Последнее подключение: $count инструментов · $date"
    }

    @JvmStatic fun taskJson(context: Context): String {
        val a = JSONArray()
        getTasks(context).forEach { t -> a.put(JSONObject().apply {
            put("id", t.id); put("title", t.title); put("prompt", t.prompt); put("agentId", t.agentId)
            put("priority", t.priority); put("mode", t.mode); put("status", t.status); put("createdAt", t.createdAt)
        }) }
        return a.toString()
    }
    @JvmStatic fun statusJson(context: Context): String {
        val tasks = getTasks(context); val nodes = getNodes(context); val profiles = getProfiles(context)
        val hooks = getIntegrations(context); val p = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val ready = (0..3).count { i -> !p.getString("url$i", "").isNullOrBlank() && !p.getString("model$i", "").isNullOrBlank() }
        return JSONObject().apply {
            put("ok", true); put("service", "AI Council AgentOS local workspace")
            put("provider_slots_configured", ready); put("queued_tasks", tasks.count { it.status == "Queued" || it.status == "Paused" })
            put("running_tasks", tasks.count { it.status == "Running" }); put("pipeline_nodes", nodes.size)
            put("enabled_agents", profiles.count { it.enabled }); put("enabled_webhooks", hooks.count { it.enabled })
            put("mcp", getMcpSummary(context))
        }.toString()
    }
}
