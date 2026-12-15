package com.aicouncil.app.ui.dashboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aicouncil.app.AgentOSAgentScheduler
import com.aicouncil.app.AgentOSSettingsWriter
import com.aicouncil.app.AgentOSTeamReadiness
import com.aicouncil.app.MainActivity
import com.aicouncil.app.runtime.AgentOSRuntimeRepository
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.flow.collect

private val ABackground = Color(0xFF0A100C)
private val ACard = Color(0xFF111914)
private val ARaised = Color(0xFF16211A)
private val AField = Color(0xFF0B140E)
private val AGreen = Color(0xFF22C55E)
private val AGreenBright = Color(0xFF34D399)
private val AMint = Color(0xFF9BE9B7)
private val AText = Color(0xFFF3F7F4)
private val AMuted = Color(0xFF8FA697)
private val ABorder = Color(0xFF223A2B)
private val AAmber = Color(0xFFF5C76E)
private val ARed = Color(0xFFFF8585)
private val ACyan = Color(0xFF38BDF8)

private data class AiChatEntry(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val reasoning: List<String> = emptyList()
)

internal object AgentOSTaskQueue {
    private fun priorityRank(priority: String): Int = when (priority) {
        "Urgent" -> 4
        "High" -> 3
        "Normal" -> 2
        "Low" -> 1
        else -> 0
    }

    fun filterAndSort(
        tasks: List<AgentOSWorkspaceStore.TaskItem>,
        query: String,
        filter: String
    ): List<AgentOSWorkspaceStore.TaskItem> {
        val normalized = query.trim()
        return tasks.asSequence()
            .filter { task ->
                when (filter) {
                    "queue" -> task.status == "Queued" || task.status == "Paused"
                    "running" -> task.status == "Running"
                    "completed" -> task.status == "Completed"
                    "failed" -> task.status == "Failed" || task.status == "Warning" || task.status == "Interrupted"
                    else -> true
                }
            }
            .filter { task ->
                normalized.isBlank() ||
                    task.title.contains(normalized, ignoreCase = true) ||
                    task.prompt.contains(normalized, ignoreCase = true) ||
                    task.id.contains(normalized, ignoreCase = true) ||
                    task.agentId.contains(normalized, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<AgentOSWorkspaceStore.TaskItem> { priorityRank(it.priority) }
                    .thenByDescending { it.updatedAt }
                    .thenByDescending { it.createdAt }
                    .thenBy { it.id }
            )
            .toList()
    }

    fun countForFilter(tasks: List<AgentOSWorkspaceStore.TaskItem>, filter: String): Int =
        filterAndSort(tasks, "", filter).size
}

class AgentOSWorkspaceActivity : ComponentActivity() {
    private var server: AgentOSLocalServer? = null
    private var workspaceResumeListener: (() -> Unit)? = null

    fun setWorkspaceResumeListener(listener: (() -> Unit)?) {
        workspaceResumeListener = listener
    }

    override fun onResume() {
        super.onResume()
        // Recover only the legacy Council Activity route. WorkManager-owned Agent runs
        // are allowed to continue while the AgentOS UI is backgrounded.
        AgentOSWorkspaceStore.recoverInterruptedCouncilRun(this)
        workspaceResumeListener?.invoke()
    }

    internal fun runCouncil(
        task: String,
        mode: Int,
        taskId: String = "",
        web: Boolean = true,
        teamPreset: AgentOSTeamPreset? = null
    ) {
        if (task.isBlank()) {
            Toast.makeText(this, "Сначала укажите задачу", Toast.LENGTH_SHORT).show()
            return
        }
        val effectiveTaskId = taskId.ifBlank { "manual-${java.util.UUID.randomUUID()}" }
        AgentOSWorkspaceStore.beginCouncilRun(this, effectiveTaskId, task)
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("workspace_screen", 0)
            putExtra("workspace_task", task)
            putExtra("workspace_mode", mode.coerceIn(0, 4))
            putExtra("workspace_web_search", web)
            putExtra("workspace_auto_run", true)
            putExtra("workspace_return_to_compose", true)
            putExtra("agentos_managed_run", true)
            putExtra("agentos_task_id", effectiveTaskId)
            teamPreset?.roles?.forEach { role ->
                putExtra("agentos_team_role_${role.providerSlot - 1}", teamPreset.buildRoleOverride(role.providerSlot))
            }
        }
        startWithDurableRun(task, effectiveTaskId, "multi_agent_review", "legacy-council", intent)
    }

    fun runAgent(task: String, profileId: String, taskId: String = "") {
        val profile = AgentOSWorkspaceStore.getProfile(this, profileId)
        if (task.isBlank() || profile == null || !profile.enabled) {
            Toast.makeText(this, "Задача пуста или профиль выключен", Toast.LENGTH_SHORT).show()
            return
        }
        val effectiveTaskId = taskId.ifBlank { "manual-${java.util.UUID.randomUUID()}" }
        AgentOSWorkspaceStore.beginAgentRun(this, effectiveTaskId, task, profile.name)
        startWithDurableRun(task, effectiveTaskId, profileId, profile.modelOverride, null, backgroundAgent = true)
    }

    private fun startWithDurableRun(
        task: String,
        taskId: String,
        agentId: String,
        modelId: String,
        intent: Intent?,
        backgroundAgent: Boolean = false
    ) {
        val providerId = if (agentId == "multi_agent_review") "legacy-council" else "primary"
        val resolvedModelId = modelId
        val accepted = AgentOSRuntimeRepository.createAndStartRunAsync(
            applicationContext,
            taskId,
            task,
            agentId,
            providerId,
            resolvedModelId,
            12,
            0L,
            backgroundAgent,
            object : AgentOSRuntimeRepository.RunStartCallback {
                override fun onReady(runId: String?, error: String?) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) {
                            if (!runId.isNullOrBlank()) {
                                if (backgroundAgent) {
                                    AgentOSWorkspaceStore.queueAgentRun(applicationContext, taskId)
                                    if (!AgentOSAgentScheduler.enqueue(applicationContext, runId)) {
                                        val reason = "WorkManager не смог принять фоновую задачу после закрытия экрана"
                                        AgentOSRuntimeRepository.finishRunAsync(
                                            applicationContext,
                                            runId,
                                            com.aicouncil.app.runtime.RunStateMachine.Status.FAILED,
                                            "",
                                            reason
                                        )
                                        AgentOSWorkspaceStore.finishAgentRun(
                                            applicationContext, taskId, task, "", reason, false
                                        )
                                        AgentOSWorkspaceStore.addNotice(applicationContext, "Агент не запущен", reason)
                                    }
                                } else {
                                    AgentOSRuntimeRepository.interruptRunAsync(
                                        applicationContext, runId, "Execution screen was not opened"
                                    )
                                }
                            }
                            return@runOnUiThread
                        }
                        if (runId.isNullOrBlank()) {
                            if (backgroundAgent) {
                                val reason = error?.take(180) ?: "Не удалось создать запись Runtime Run"
                                AgentOSWorkspaceStore.finishAgentRun(applicationContext, taskId, task, "", reason, false)
                                AgentOSWorkspaceStore.addNotice(applicationContext, "Агент не запущен", reason)
                                workspaceResumeListener?.invoke()
                            } else {
                                Toast.makeText(
                                    this@AgentOSWorkspaceActivity,
                                    error?.take(120) ?: "Журнал Run недоступен",
                                    Toast.LENGTH_LONG
                                ).show()
                                intent?.let { startActivity(it) }
                            }
                            return@runOnUiThread
                        }

                        intent?.putExtra("agentos_run_id", runId)
                        if (backgroundAgent) {
                            AgentOSWorkspaceStore.queueAgentRun(applicationContext, taskId)
                            if (AgentOSAgentScheduler.enqueue(applicationContext, runId)) {
                                Toast.makeText(
                                    this@AgentOSWorkspaceActivity,
                                    "Агент запущен. Выполнение продолжится в фоне.",
                                    Toast.LENGTH_LONG
                                ).show()
                                workspaceResumeListener?.invoke()
                            } else {
                                AgentOSRuntimeRepository.finishRunAsync(
                                    applicationContext,
                                    runId,
                                    com.aicouncil.app.runtime.RunStateMachine.Status.FAILED,
                                    "",
                                    "WorkManager could not enqueue the agent run"
                                )
                                val reason = "WorkManager не смог поставить AgentOS Run в очередь"
                                AgentOSWorkspaceStore.finishAgentRun(
                                    applicationContext, taskId, task, "", reason, false
                                )
                                AgentOSWorkspaceStore.addNotice(applicationContext, "Фоновый запуск недоступен", reason)
                                workspaceResumeListener?.invoke()
                            }
                        } else {
                            startActivity(intent)
                        }
                    }
                }
            }
        )
        if (!accepted) {
            if (backgroundAgent) {
                val reason = "Очередь Runtime занята; AgentOS не смог принять фоновую задачу"
                AgentOSWorkspaceStore.finishAgentRun(applicationContext, taskId, task, "", reason, false)
                AgentOSWorkspaceStore.addNotice(applicationContext, "Агент не запущен", reason)
                workspaceResumeListener?.invoke()
            } else {
                Toast.makeText(
                    this,
                    "Очередь Runtime занята; запуск не начат",
                    Toast.LENGTH_LONG
                ).show()
                intent?.let { startActivity(it) }
            }
        }
    }

    fun startServer(): Boolean {
        if (server == null) server = AgentOSLocalServer(this)
        return server?.start() == true
    }

    fun stopServer() { server?.stop() }
    fun serverRunning() = server?.isRunning == true
    fun serverPort() = server?.port ?: AgentOSWorkspaceStore.getServerPort(this)
    fun serverError() = server?.error.orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(10, 16, 12)
        window.navigationBarColor = android.graphics.Color.rgb(9, 14, 11)
        setContent { AgentOSTheme { AgentOSRoot(this) } }
    }

    override fun onDestroy() {
        server?.close()
        server = null
        super.onDestroy()
    }
}

@Composable
private fun AgentOSTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AGreen,
            onPrimary = Color(0xFF052012),
            secondary = AMint,
            background = ABackground,
            surface = ACard,
            surfaceVariant = ARaised,
            onSurface = AText,
            onSurfaceVariant = AMuted,
            outline = ABorder,
            error = ARed
        ),
        content = content
    )
}

@Composable
private fun AgentOSRoot(activity: AgentOSWorkspaceActivity) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) } // AgentOS is the only entry point; start on Home
    var revision by remember { mutableIntStateOf(0) }
    var taskDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<AgentOSWorkspaceStore.TaskItem?>(null) }
    var nodeDialog by remember { mutableStateOf<AgentOSWorkspaceStore.PipelineNode?>(null) }
    var addNode by remember { mutableStateOf(false) }
    var agentDialog by remember { mutableStateOf<AgentOSWorkspaceStore.AgentProfile?>(null) }
    var messageAgent by remember { mutableStateOf<AgentOSWorkspaceStore.AgentProfile?>(null) }
    var selectedTeam by remember { mutableStateOf<AgentOSTeamPreset?>(null) }
    var webhookDialog by remember { mutableStateOf(false) }
    var consoleDialog by remember { mutableStateOf(false) }
    var commandDialog by remember { mutableStateOf(false) }
    var noticeDialog by remember { mutableStateOf(false) }
    var settingsDialog by remember { mutableStateOf(false) }
    var providerSettingsDialog by remember { mutableStateOf(false) }
    var agentConnectionDialog by remember { mutableStateOf(false) }
    var serverState by remember { mutableStateOf(activity.serverRunning()) }
    var serverLabel by remember { mutableStateOf(if (activity.serverRunning()) "ONLINE :${activity.serverPort()}" else "SERVER: OFF") }
    var exportData by remember { mutableStateOf("") }

    val chatEntries = remember {
        mutableStateListOf(
            AiChatEntry(
                id = "init-1",
                isUser = false,
                text = "AgentOS Command Center готов. Команды управления выполняются локально; обычный текст добавляется в очередь и запускается через AI Council или автономного агента.",
                reasoning = listOf(
                    "1. Состояние задач и узлов читается из AgentOSWorkspaceStore.",
                    "2. Настройки API и MCP остаются в существующих настройках AI Council."
                )
            )
        )
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) try {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(exportData) }
            Toast.makeText(context, "Файл сохранён", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, e.message ?: "Ошибка экспорта", Toast.LENGTH_LONG).show()
        }
    }

    fun refresh() { revision++ }
    LaunchedEffect(context) {
        AgentOSWorkspaceStore.events.collect { revision++ }
    }
    DisposableEffect(activity) {
        activity.setWorkspaceResumeListener { revision++ }
        onDispose { activity.setWorkspaceResumeListener(null) }
    }
    fun export(name: String, value: String) { exportData = value; exportLauncher.launch(name) }

    val tasks = remember(revision) { AgentOSWorkspaceStore.getTasks(context) }
    val nodes = remember(revision) { AgentOSWorkspaceStore.getNodes(context) }
    val profiles = remember(revision) { AgentOSWorkspaceStore.getProfiles(context) }
    val providerSettings = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val teamReadiness = remember(revision) {
        AgentOSTeamReadiness.evaluate(
            Array(4) { slot -> providerSettings.getString("url$slot", "").orEmpty() },
            Array(4) { slot -> providerSettings.getString("model$slot", "").orEmpty() },
            providerSettings.getBoolean("freeOnly", false),
            BooleanArray(4) { slot -> providerSettings.getBoolean("freeProvider$slot", false) },
            providerSettings.getBoolean("localOnlyMode", false)
        )
    }
    val hooks = remember(revision) { AgentOSWorkspaceStore.getIntegrations(context) }
    val runs = remember(revision) { AgentOSWorkspaceStore.getRuns(context) }
    val notices = remember(revision) { AgentOSWorkspaceStore.getNotifications(context) }
    val console = remember(revision) { AgentOSWorkspaceStore.getConsole(context) }
    val unread = remember(revision) { AgentOSWorkspaceStore.unreadCount(context) }

    Scaffold(
        containerColor = ABackground,
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(ABackground)
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { tab = 2 },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .background(Brush.radialGradient(listOf(AGreenBright, Color(0xFF144228))), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✳", color = Color(0xFF041A0E), fontWeight = FontWeight.Black, fontSize = 16.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("AgentOS", color = AText, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }

                // Primary context action (▶ on Pipeline, + on others)
                HeaderIconBtn(
                    label = if (tab == 2) "▶" else "+",
                    highlighted = true
                ) {
                    when (tab) {
                        2 -> {
                            val next = tasks.firstOrNull { it.status == "Queued" || it.status == "Paused" }
                            if (next != null) activity.runCouncil(next.prompt, next.mode, next.id)
                            else Toast.makeText(context, "Введите задачу в блоке запуска ниже", Toast.LENGTH_SHORT).show()
                        }
                        1 -> taskDialog = true
                        4 -> webhookDialog = true
                        else -> commandDialog = true
                    }
                }
                Spacer(Modifier.width(6.dp))
                HeaderIconBtn(">_") { consoleDialog = true }
                Spacer(Modifier.width(6.dp))
                HeaderIconBtn("✦") { commandDialog = true }
                Spacer(Modifier.width(6.dp))
                Box {
                    HeaderIconBtn("🔔") { noticeDialog = true }
                    if (unread > 0) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 5.dp, end = 5.dp)
                                .size(7.dp)
                                .background(AGreenBright, CircleShape)
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                HeaderIconBtn("◉") { settingsDialog = true }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF090E0B), tonalElevation = 0.dp) {
                listOf("Home" to "⌂", "Tasks" to "☑", "Workflows" to "⌘", "Agents" to "◈", "Integrations" to "❖")
                    .forEachIndexed { i, item ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AGreenBright,
                                selectedTextColor = AGreenBright,
                                unselectedIconColor = AMuted,
                                unselectedTextColor = AMuted,
                                indicatorColor = AGreen.copy(alpha = 0.14f)
                            ),
                            icon = { Text(item.second, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                            label = { Text(item.first, maxLines = 1, fontSize = 10.sp) }
                        )
                    }
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (tab) {
                0 -> DashboardScreen(
                    context = context,
                    tasks = tasks,
                    profiles = profiles,
                    nodes = nodes,
                    runs = runs,
                    hooks = hooks,
                    onAdd = { taskDialog = true },
                    onPipeline = { tab = 2 },
                    onTasks = { tab = 1 },
                    onOpenAi = { commandDialog = true },
                    onCouncil = { activity.runCouncil(it.prompt, it.mode, it.id) },
                    onAgent = { activity.runAgent(it.prompt, it.agentId, it.id) }
                )
                1 -> TasksScreen(
                    tasks = tasks,
                    onAdd = { taskDialog = true },
                    onEdit = { editingTask = it },
                    onCouncil = { activity.runCouncil(it.prompt, it.mode, it.id) },
                    onAgent = { activity.runAgent(it.prompt, it.agentId, it.id) },
                    onStatus = { item, state ->
                        val isBackgroundPauseOrResume = state == "Paused"
                                || (state == "Queued" && item.status == "Paused")
                        if (isBackgroundPauseOrResume) {
                            val accepted = if (state == "Paused") {
                                AgentOSAgentScheduler.pauseTask(context, item.id)
                            } else {
                                AgentOSAgentScheduler.resumeTask(context, item.id)
                            }
                            if (!accepted) {
                                Toast.makeText(context, "Runtime занят: состояние задачи не изменено", Toast.LENGTH_LONG).show()
                            }
                            // The scheduler updates Room and the legacy queue asynchronously.
                            // The Store SharedFlow triggers the UI refresh once the action commits.
                        } else {
                            AgentOSWorkspaceStore.setTaskStatus(context, item.id, state)
                            refresh()
                        }
                    },
                    onDelete = { item -> AgentOSWorkspaceStore.deleteTask(context, item.id); refresh() }
                )
                2 -> PipelineScreen(
                    nodes = nodes,
                    prefs = context.getSharedPreferences("agentos_workspace_v1", Context.MODE_PRIVATE),
                    queued = tasks.count { it.status == "Queued" },
                    isRunning = runs.any { it.status == "Running" },
                    onEdit = { nodeDialog = it },
                    onAdd = { addNode = true },
                    onExport = {
                        val json = JSONObject().put("schemaVersion", 1)
                            .put("nodes", JSONArray().apply {
                                nodes.forEach { n ->
                                    put(
                                        JSONObject()
                                            .put("id", n.id)
                                            .put("code", n.code)
                                            .put("name", n.name)
                                            .put("stage", n.stage)
                                            .put("type", n.type)
                                            .put("status", n.status)
                                            .put("enabled", n.enabled)
                                            .put("tag", n.tag)
                                            .put("payload", JSONObject(n.payload))
                                    )
                                }
                            }).toString(2)
                        export("agentos-pipeline.json", json)
                    },
                    onOpenAi = { commandDialog = true },
                    onOpenConsole = { consoleDialog = true },
                    onRun = { activity.runCouncil(it, 3, "", nodes.any { n -> n.enabled && n.stage == "Api" }) }
                )
                3 -> AgentsScreen(
                    profiles = profiles,
                    default = AgentOSWorkspaceStore.getDefaultAgent(context),
                    teamPresets = AgentOSTeamPresets.all,
                    readiness = teamReadiness,
                    onEdit = { agentDialog = it },
                    onToggle = { profile, enabled -> AgentOSWorkspaceStore.saveProfile(context, profile.copy(enabled = enabled)); refresh() },
                    onDefault = { AgentOSWorkspaceStore.setDefaultAgent(context, it); refresh() },
                    onMessage = { profile -> messageAgent = profile },
                    onRunTeam = { selectedTeam = it },
                    onOpenProviderSettings = { providerSettingsDialog = true }
                )
                else -> IntegrationsScreen(
                    context = context,
                    hooks = hooks,
                    onManageModels = { providerSettingsDialog = true },
                    onManageAgent = { agentConnectionDialog = true },
                    onAdd = { webhookDialog = true },
                    onToggle = { hook, enabled -> AgentOSWorkspaceStore.setIntegrationEnabled(context, hook.id, enabled); refresh() },
                    onDelete = { hook -> AgentOSWorkspaceStore.removeIntegration(context, hook.id); refresh() },
                    onTest = { hook -> testWebhook(context, hook) { refresh() } }
                )
            }
        }
    }

    if (taskDialog) TaskDialog(
        existing = null,
        profiles = profiles.filter { it.enabled },
        default = AgentOSWorkspaceStore.getDefaultAgent(context),
        onDismiss = { taskDialog = false }
    ) { title, prompt, agent, priority, mode ->
        AgentOSWorkspaceStore.addTask(context, title, prompt, agent, priority, mode)
        taskDialog = false
        refresh()
    }

    editingTask?.let { selectedTask ->
        TaskDialog(
            existing = selectedTask,
            profiles = profiles.filter { it.enabled },
            default = selectedTask.agentId,
            onDismiss = { editingTask = null }
        ) { title, prompt, agent, priority, mode ->
            AgentOSWorkspaceStore.updateTask(context, selectedTask.id) { current ->
                current.copy(
                    title = title.take(120),
                    prompt = prompt.take(100000),
                    agentId = agent,
                    priority = priority,
                    mode = mode.coerceIn(0, 4),
                    updatedAt = System.currentTimeMillis()
                )
            }
            editingTask = null
            refresh()
        }
    }

    if (nodeDialog != null || addNode) NodeDialog(
        nodeDialog,
        nodes.size,
        context.getSharedPreferences("agentos_workspace_v1", Context.MODE_PRIVATE).getBoolean("pipeline_locked", false),
        { nodeDialog = null; addNode = false },
        { saved ->
            val current = AgentOSWorkspaceStore.getNodes(context).toMutableList()
            val index = current.indexOfFirst { it.id == saved.id }
            if (index >= 0) current[index] = saved else current.add(saved)
            AgentOSWorkspaceStore.saveNodes(context, current)
            nodeDialog = null; addNode = false; refresh()
        },
        { id -> AgentOSWorkspaceStore.saveNodes(context, nodes.filterNot { it.id == id }); nodeDialog = null; refresh() }
    )

    if (agentDialog != null) AgentDialog(agentDialog!!, { agentDialog = null }) {
        AgentOSWorkspaceStore.saveProfile(context, it)
        agentDialog = null
        refresh()
    }

    if (messageAgent != null) AgentMessageDialog(messageAgent!!, { messageAgent = null }) { prompt ->
        val selected = messageAgent
        messageAgent = null
        if (selected != null) activity.runAgent(prompt, selected.id)
    }

    if (selectedTeam != null) AgentOSTeamRunDialog(
        preset = selectedTeam!!,
        readiness = teamReadiness,
        onDismiss = { selectedTeam = null },
        onOpenProviderSettings = {
            selectedTeam = null
            providerSettingsDialog = true
        },
        onRun = { task ->
            val preset = selectedTeam
            selectedTeam = null
            if (preset != null) {
                activity.runCouncil(
                    preset.buildPrompt(task),
                    preset.mode,
                    web = preset.webSearch && !teamReadiness.isLocalOnlyEnabled,
                    teamPreset = preset
                )
            }
        }
    )

    if (webhookDialog) WebhookDialog({ webhookDialog = false }) { name, url ->
        try {
            AgentOSWorkspaceStore.addIntegration(context, name, url)
            webhookDialog = false
            refresh()
        } catch (e: Exception) {
            Toast.makeText(context, e.message ?: "Некорректный URL", Toast.LENGTH_LONG).show()
        }
    }

    if (consoleDialog) ConsoleDialog(
        logs = console,
        serverRunning = serverState,
        serverLabel = serverLabel,
        onDismiss = { consoleDialog = false },
        onClear = { AgentOSWorkspaceStore.clearConsole(context); refresh() },
        onCommand = { command ->
            val response = executeConsoleCommand(
                command, context, activity, ::refresh,
                { running, label -> serverState = running; serverLabel = label },
                { export("agentos-export.json", it) }
            )
            refresh()
            response
        }
    )

    if (commandDialog) CommandDialog(
        entries = chatEntries,
        subtitle = "${hooks.count { it.enabled }} connected · ${hooks.count { !it.enabled }} available",
        onNewThread = {
            chatEntries.clear()
            chatEntries.add(
                AiChatEntry(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    text = "Новая сессия AI Command Center открыта.",
                    reasoning = listOf("1. Контекст текущего диалога очищен.", "2. Команды по-прежнему обрабатываются локальным маршрутизатором AgentOS.")
                )
            )
        },
        onDismiss = { commandDialog = false }
    ) { prompt ->
        chatEntries.add(AiChatEntry(UUID.randomUUID().toString(), isUser = true, text = prompt))
        val response = executeAiCommand(prompt, context, activity, ::refresh) {
            agentConnectionDialog = true
        }
        chatEntries.add(
            AiChatEntry(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = response,
                reasoning = listOf(
                    "1. Разбор команды через локальный маршрутизатор AgentOS.",
                    "2. Синхронизация состояния с AgentOSWorkspaceStore."
                )
            )
        )
        refresh()
    }

    if (noticeDialog) NoticeDialog(notices, { noticeDialog = false }) {
        AgentOSWorkspaceStore.markNotificationsRead(context)
        refresh()
    }

    if (settingsDialog) SettingsDialog(
        profiles,
        AgentOSWorkspaceStore.getDefaultAgent(context),
        { settingsDialog = false },
        { AgentOSWorkspaceStore.setDefaultAgent(context, it); refresh() },
        {
            settingsDialog = false
            providerSettingsDialog = true
        }
    )

    if (providerSettingsDialog) ProviderSettingsDialog(
        context = context,
        onDismiss = { providerSettingsDialog = false },
        onSaved = { providerSettingsDialog = false; refresh() }
    )

    if (agentConnectionDialog) AgentConnectionSettingsDialog(
        context = context,
        onDismiss = { agentConnectionDialog = false },
        onSaved = { agentConnectionDialog = false; refresh() }
    )
}

@Composable
private fun HeaderIconBtn(label: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick),
        color = if (highlighted) Color(0xFF102518) else Color(0xFF141C17),
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(1.dp, if (highlighted) AGreenBright.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (highlighted) AGreenBright else AText,
                fontWeight = FontWeight.Bold,
                fontSize = if (label == ">_") 12.sp else 14.sp,
                fontFamily = if (label == ">_") FontFamily.Monospace else FontFamily.Default
            )
        }
    }
}

@Composable
private fun DashboardScreen(
    context: Context,
    tasks: List<AgentOSWorkspaceStore.TaskItem>,
    profiles: List<AgentOSWorkspaceStore.AgentProfile>,
    nodes: List<AgentOSWorkspaceStore.PipelineNode>,
    runs: List<AgentOSWorkspaceStore.RunRecord>,
    hooks: List<AgentOSWorkspaceStore.CustomIntegration>,
    onAdd: () -> Unit,
    onPipeline: () -> Unit,
    onTasks: () -> Unit,
    onOpenAi: () -> Unit,
    onCouncil: (AgentOSWorkspaceStore.TaskItem) -> Unit,
    onAgent: (AgentOSWorkspaceStore.TaskItem) -> Unit
) {
    val settings = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val providers = (0..3).count { i ->
        !settings.getString("url$i", "").isNullOrBlank() && !settings.getString("model$i", "").isNullOrBlank()
    }
    val queued = tasks.count { it.status == "Queued" || it.status == "Paused" }
    val running = tasks.count { it.status == "Running" }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("AgentOS", color = AText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Автономная среда выполнения задач · $providers провайдеров настроено", color = AMuted, style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onOpenAi,
                border = BorderStroke(1.dp, AGreenBright.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = AGreen.copy(alpha = 0.14f))
            ) {
                Text("Ask AI", color = AGreenBright, fontSize = 12.sp)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard(Modifier.weight(1f), "Очередь", queued.toString(), "ожидают", AGreenBright)
            MetricCard(Modifier.weight(1f), "Активно", running.toString(), "в работе", AAmber)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard(Modifier.weight(1f), "Агенты", profiles.count { it.enabled }.toString(), "профилей включено", AMint)
            MetricCard(Modifier.weight(1f), "Узлы", nodes.count { it.enabled }.toString(), "активных из ${nodes.size}", AGreenBright)
        }

        // Sparkline card derived from real run records
        OsCard {
            val recent = runs.take(6).reversed()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Статусы последних запусков (${recent.size})", color = AText, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                Text(recent.lastOrNull()?.status ?: "No runs", color = AGreenBright, style = MaterialTheme.typography.labelSmall)
            }
            if (recent.isEmpty()) {
                Text("Запустите задачу, чтобы увидеть последовательность статусов.", color = AMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                Text("Высота точек условно отображает статус, а не качество ответа.", color = AMuted, style = MaterialTheme.typography.labelSmall)
                Canvas(Modifier.fillMaxWidth().height(54.dp).padding(vertical = 4.dp)) {
                    val scores = recent.map { r ->
                        when (r.status.lowercase()) {
                            "completed", "success" -> 0.94f
                            "running" -> 0.78f
                            "failed", "interrupted" -> 0.45f
                            else -> 0.65f
                        }
                    }
                    val stepX = if (scores.size > 1) size.width / (scores.size - 1) else size.width / 2f
                    val path = Path()
                    scores.forEachIndexed { idx, v ->
                        val x = if (scores.size > 1) idx * stepX else size.width / 2f
                        val y = size.height - (v * (size.height - 12f)) - 6f
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color = AGreenBright, style = Stroke(width = 4f, cap = StrokeCap.Round))
                    scores.forEachIndexed { idx, v ->
                        val x = if (scores.size > 1) idx * stepX else size.width / 2f
                        val y = size.height - (v * (size.height - 12f)) - 6f
                        drawCircle(ABackground, radius = 7f, center = Offset(x, y))
                        drawCircle(AGreenBright, radius = 4.5f, center = Offset(x, y))
                    }
                }
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF0D1D14), Color(0xFF0B2416), Color(0xFF0A1610))))
                .border(1.dp, AGreenBright.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
                .padding(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AGENT RUNTIME", color = AGreenBright, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Цель → план → инструменты → проверка → результат", color = AText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("${nodes.count { it.enabled }} активных узлов · ${runs.size} запусков в истории", color = AMuted, style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = onPipeline,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))
                ) { Text("Открыть Workflow Studio", fontWeight = FontWeight.SemiBold) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedButton(onClick = onAdd, modifier = Modifier.weight(1f)) { Text("+ Новая задача", color = AMint) }
            OutlinedButton(onClick = onTasks, modifier = Modifier.weight(1f)) { Text("Очередь задач →", color = AMint) }
        }

        OsCard {
            Text("Последние запуски", color = AText, fontWeight = FontWeight.Bold)
            if (runs.isEmpty()) Text("Запусков пока нет.", color = AMuted)
            runs.take(5).forEach { run ->
                Divider(color = ABorder)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(run.task, color = AText, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${run.route.uppercase()} · ${formatTime(run.startedAt)}", color = AMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    StatusPill(run.status)
                }
            }
        }

        val next = tasks.firstOrNull { it.status == "Queued" || it.status == "Paused" }
        if (next != null) OsCard {
            Text("Следующая задача", color = AGreenBright, style = MaterialTheme.typography.labelSmall)
            Text(next.title, color = AText, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onCouncil(next) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))
                ) { Text("Совет ИИ") }
                OutlinedButton(onClick = { onAgent(next) }, modifier = Modifier.weight(1f)) { Text("Агент", color = AMint) }
            }
        }
    }
}

@Composable
private fun MetricCard(modifier: Modifier, label: String, value: String, caption: String, color: Color) {
    OsCard(modifier) {
        Text(label.uppercase(), color = AMuted, style = MaterialTheme.typography.labelSmall)
        Text(value, color = color, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(caption, color = AMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun TasksScreen(
    tasks: List<AgentOSWorkspaceStore.TaskItem>,
    onAdd: () -> Unit,
    onEdit: (AgentOSWorkspaceStore.TaskItem) -> Unit,
    onCouncil: (AgentOSWorkspaceStore.TaskItem) -> Unit,
    onAgent: (AgentOSWorkspaceStore.TaskItem) -> Unit,
    onStatus: (AgentOSWorkspaceStore.TaskItem, String) -> Unit,
    onDelete: (AgentOSWorkspaceStore.TaskItem) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    val filters = listOf(
        "all" to "Все",
        "queue" to "Очередь",
        "running" to "В работе",
        "completed" to "Готово",
        "failed" to "Ошибки"
    )
    val visibleTasks = remember(tasks, query, filter) {
        AgentOSTaskQueue.filterAndSort(tasks, query, filter)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Tasks", color = AText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "${tasks.count { it.status == "Queued" || it.status == "Paused" }} ожидают · " +
                        "${tasks.count { it.status == "Running" }} выполняются · " +
                        "${tasks.count { it.status == "Completed" }} завершено",
                    color = AMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) {
                Text("+ Задача")
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(200) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Поиск по названию, описанию или ID") },
            colors = osFieldColors()
        )

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            filters.forEach { (key, label) ->
                val count = AgentOSTaskQueue.countForFilter(tasks, key)
                FilterChip(
                    selected = filter == key,
                    onClick = { filter = key },
                    label = { Text("$label · $count") }
                )
            }
        }

        when {
            tasks.isEmpty() -> EmptyState(
                "Очередь пуста",
                "Создайте задачу и отправьте её в Совет ИИ или автономного агента."
            )
            visibleTasks.isEmpty() -> EmptyState(
                "Ничего не найдено",
                "Измените запрос поиска или выберите другой фильтр."
            )
        }

        visibleTasks.forEach { task ->
            OsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(task.title, color = AText, fontWeight = FontWeight.Bold)
                        Text(
                            "${task.priority} · ${task.agentId} · запусков: ${task.runCount}",
                            color = AMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    StatusPill(task.status)
                }
                Text(
                    task.prompt,
                    color = AMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { onCouncil(task) },
                        modifier = Modifier.weight(1f),
                        enabled = task.status != "Running",
                        colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))
                    ) { Text("Совет ИИ") }
                    OutlinedButton(
                        onClick = { onAgent(task) },
                        modifier = Modifier.weight(1f),
                        enabled = task.status != "Running"
                    ) { Text("Агент", color = AMint) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onEdit(task) }, enabled = task.status != "Running") {
                        Text("Изменить", color = AMint)
                    }
                    when (task.status) {
                        "Queued" -> TextButton(onClick = { onStatus(task, "Paused") }) { Text("Пауза", color = AAmber) }
                        "Paused" -> TextButton(onClick = { onStatus(task, "Queued") }) { Text("В очередь", color = AMint) }
                        "Completed" -> Unit
                        "Running" -> Text("Выполняется", color = AAmber, style = MaterialTheme.typography.labelSmall)
                        else -> TextButton(onClick = { onStatus(task, "Queued") }) { Text("Повторить", color = AMint) }
                    }
                    if (task.status != "Completed" && task.status != "Running") {
                        TextButton(onClick = { onStatus(task, "Completed") }) {
                            Text("Завершить", color = AMint)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onDelete(task) }, enabled = task.status != "Running") {
                        Text("Удалить", color = ARed)
                    }
                }
                if (task.result.isNotBlank()) {
                    Divider(color = ABorder)
                    Text("Последний результат", color = AGreenBright, style = MaterialTheme.typography.labelSmall)
                    Text(
                        task.result,
                        color = AText,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PipelineScreen(
    nodes: List<AgentOSWorkspaceStore.PipelineNode>,
    prefs: android.content.SharedPreferences,
    queued: Int,
    isRunning: Boolean,
    onEdit: (AgentOSWorkspaceStore.PipelineNode) -> Unit,
    onAdd: () -> Unit,
    onExport: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenConsole: () -> Unit,
    onRun: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var stage by rememberSaveable { mutableStateOf("Trigger") }
    var task by rememberSaveable { mutableStateOf("") }
    var locked by remember { mutableStateOf(prefs.getBoolean("pipeline_locked", false)) }
    var badges by remember { mutableStateOf(prefs.getBoolean("show_stage_badges", false)) }
    var name by remember { mutableStateOf(prefs.getString("pipeline_name", "Workflow Agent Research Pipeline") ?: "Workflow Agent Research Pipeline") }
    var rename by remember { mutableStateOf(false) }
    var showRunInput by remember { mutableStateOf(false) }

    val stages = listOf("Trigger", "Agent", "Api", "Condition", "Output", "All")
    val visible = nodes.filter {
        query.isBlank() || it.code.contains(query, true) || it.name.contains(query, true) || it.type.contains(query, true)
    }

    val nodeBounds = remember { mutableStateMapOf<String, Rect>() }
    var canvasBounds by remember { mutableStateOf<Rect?>(null) }
    val dashPhase by rememberInfiniteTransition(label = "flow").animateFloat(
        initialValue = 0f,
        targetValue = -24f,
        animationSpec = infiniteRepeatable(tween(750, easing = LinearEasing), RepeatMode.Restart),
        label = "dash"
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PageHeading("PIPELINE VIEW", "Pipeline", "Редактор визуальной схемы. Запуск задачи передаётся в AI Council (режим «Глубокий анализ»); произвольный DAG из узлов пока не исполняется.")
        // Search Bar + Settings
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Search For anything", color = AMuted, fontSize = 13.sp) },
                colors = osFieldColors(),
                shape = RoundedCornerShape(14.dp)
            )
            HeaderIconBtn("⚙") { showRunInput = !showRunInput }
        }

        // Pipeline Title
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = AText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (locked) StatusPill("Locked")
        }

        // Stage Tabs (Underline style matching Canvas)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            stages.forEach { st ->
                val active = stage == st
                Column(
                    Modifier
                        .clickable { stage = st }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (st == "All") "All" else st,
                        color = if (active) AText else AMuted,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .width(36.dp)
                            .height(2.dp)
                            .background(if (active) AGreenBright else Color.Transparent, CircleShape)
                    )
                }
            }
        }

        // Dot-Matrix Node Graph Canvas
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF0B130E))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                .padding(10.dp)
        ) {
            Canvas(Modifier.matchParentSize().onGloballyPositioned { canvasBounds = it.boundsInRoot() }) {
                // Dotted matrix background
                val spacing = 14.dp.toPx()
                var x = spacing / 2f
                while (x < size.width) {
                    var y = spacing / 2f
                    while (y < size.height) {
                        drawCircle(AGreenBright.copy(alpha = 0.14f), radius = 1.1.dp.toPx(), center = Offset(x, y))
                        y += spacing
                    }
                    x += spacing
                }

                // Dynamic cubic Bezier connectors between nodes
                val ordered = visible.take(5)
                if (ordered.size >= 3) {
                    val pairs = buildList {
                        add(ordered[0].id to ordered[2].id)
                        add(ordered[1].id to ordered[2].id)
                        if (ordered.size >= 4) add(ordered[2].id to ordered[3].id)
                        if (ordered.size >= 5) add(ordered[2].id to ordered[4].id)
                    }
                    val effect = if (isRunning) PathEffect.dashPathEffect(floatArrayOf(12f, 12f), dashPhase) else null
                    pairs.forEach { (fromId, toId) ->
                        val a = nodeBounds[fromId]
                        val b = nodeBounds[toId]
                        val canvasRect = canvasBounds
                        if (a != null && b != null && canvasRect != null) {
                            // Node and canvas positions are both measured in root coordinates.
                            val startX = a.center.x - canvasRect.left
                            val startY = a.bottom - canvasRect.top
                            val endX = b.center.x - canvasRect.left
                            val endY = b.top - canvasRect.top
                            val midY = (startY + endY) / 2f
                            val p = Path().apply {
                                moveTo(startX, startY)
                                cubicTo(startX, midY, endX, midY, endX, endY)
                            }
                            drawPath(
                                p,
                                color = AGreenBright.copy(alpha = 0.58f),
                                style = Stroke(width = 2.dp.toPx(), pathEffect = effect)
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (visible.isEmpty()) {
                    EmptyState("Узлы не найдены", "Сбросьте поиск или добавьте новый узел.")
                } else {
                    // Top Row (first 2 nodes)
                    if (visible.size >= 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CanvasNodeCard(visible[0], stage, badges, locked, Modifier.weight(1f),
                                { nodeBounds[visible[0].id] = it }) { onEdit(visible[0]) }
                            CanvasNodeCard(visible[1], stage, badges, locked, Modifier.weight(1f),
                                { nodeBounds[visible[1].id] = it }) { onEdit(visible[1]) }
                        }
                    } else {
                        CanvasNodeCard(visible[0], stage, badges, locked, Modifier.fillMaxWidth(0.55f).align(Alignment.CenterHorizontally),
                            { nodeBounds[visible[0].id] = it }) { onEdit(visible[0]) }
                    }

                    // Center Node (3rd node)
                    if (visible.size >= 3) {
                        CanvasNodeCard(visible[2], stage, badges, locked, Modifier.fillMaxWidth(0.56f).align(Alignment.CenterHorizontally),
                            { nodeBounds[visible[2].id] = it }) { onEdit(visible[2]) }
                    }

                    // Bottom Row (4th & 5th nodes)
                    if (visible.size >= 4) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CanvasNodeCard(visible[3], stage, badges, locked, Modifier.weight(1f),
                                { nodeBounds[visible[3].id] = it }) { onEdit(visible[3]) }
                            if (visible.size >= 5) {
                                CanvasNodeCard(visible[4], stage, badges, locked, Modifier.weight(1f),
                                    { nodeBounds[visible[4].id] = it }) { onEdit(visible[4]) }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    // Extra nodes (6+)
                    visible.drop(5).chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { extra ->
                                CanvasNodeCard(extra, stage, badges, locked, Modifier.weight(1f),
                                    { nodeBounds[extra.id] = it }) { onEdit(extra) }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                // + Add Node Circle Button
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Surface(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !locked, onClick = onAdd),
                        color = Color(0xFF13261B),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, AGreenBright.copy(alpha = 0.55f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("+", color = AMint, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                    }
                }
            }
        }

        // Docked 8-Icon Floating Action Toolbar (matching Canvas)
        Surface(
            modifier = Modifier.align(Alignment.CenterHorizontally),
            color = Color(0xFF131B16),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolbarIcon("⚙", false) { showRunInput = !showRunInput }
                ToolbarIcon("👁", badges) {
                    badges = !badges
                    prefs.edit().putBoolean("show_stage_badges", badges).apply()
                }
                ToolbarIcon("🔗", false) {
                    clipboard.setText(AnnotatedString("agentos://pipeline/${name.lowercase().replace(' ', '-')}"))
                    Toast.makeText(context, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
                }
                ToolbarIcon("📄", false, onClick = onExport)
                ToolbarIcon("🔒", locked) {
                    locked = !locked
                    prefs.edit().putBoolean("pipeline_locked", locked).apply()
                    Toast.makeText(context, if (locked) "Канвас заблокирован" else "Канвас разблокирован", Toast.LENGTH_SHORT).show()
                }
                ToolbarIcon("✎", false) { rename = true }
                ToolbarIcon("✦", true, onClick = onOpenAi)
                ToolbarIcon("➤", true) {
                    if (task.isNotBlank()) onRun(task) else showRunInput = true
                }
            }
        }

        // Expandable / Quick Run Workflow Card
        AnimatedVisibility(visible = showRunInput || queued > 0) {
            OsCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Запуск через AgentOS ($queued в очереди)", color = AGreenBright, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = onOpenConsole) { Text(">_ Логи", color = AMint, fontSize = 11.sp) }
                }
                OutlinedTextField(
                    value = task,
                    onValueChange = { task = it.take(100000) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp),
                    label = { Text("Задача для pipeline") },
                    minLines = 2,
                    colors = osFieldColors()
                )
                Button(
                    onClick = {
                        if (nodes.none { it.enabled && it.stage == "Agent" } || nodes.none { it.enabled && it.stage == "Output" }) {
                            Toast.makeText(context, "Нужны включённые узлы Agent и Output", Toast.LENGTH_LONG).show()
                        } else onRun(task)
                    },
                    enabled = task.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))
                ) { Text("▶ Запустить через Совет ИИ", fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    if (rename) {
        var edited by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("Pipeline name") },
            text = { OutlinedTextField(edited, { edited = it }, singleLine = true, colors = osFieldColors()) },
            confirmButton = {
                TextButton(onClick = {
                    name = edited.trim().ifBlank { "Workflow Agent Research Pipeline" }
                    prefs.edit().putString("pipeline_name", name).apply()
                    rename = false
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun CanvasNodeCard(
    node: AgentOSWorkspaceStore.PipelineNode,
    activeStage: String,
    showBadge: Boolean,
    locked: Boolean,
    modifier: Modifier,
    onPositioned: (androidx.compose.ui.geometry.Rect) -> Unit,
    onClick: () -> Unit
) {
    val stageMatch = activeStage == "All" || node.stage.equals(activeStage, ignoreCase = true)
    val borderColor = if (stageMatch && node.enabled) AGreenBright.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.12f)
    val badgeSymbol = when (node.stage) {
        "Agent" -> "⬢"
        "Condition" -> "🛡"
        "Api" -> "API"
        "Output" -> "◈"
        else -> "▤"
    }

    Surface(
        modifier = modifier
            .onGloballyPositioned { coords -> onPositioned(coords.boundsInRoot()) }
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = !locked, onClick = onClick),
        color = ACard.copy(alpha = if (stageMatch) 0.96f else 0.72f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(6.dp).background(if (node.enabled) AGreenBright else AAmber, CircleShape))
                    Text(node.code, color = AText, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (showBadge) {
                    Text(node.stage, color = AGreenBright, fontSize = 9.sp, modifier = Modifier.background(AGreen.copy(alpha = 0.18f), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
                }
            }

            // Visual Header Box
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF091710))
                    .border(1.dp, AGreenBright.copy(alpha = 0.22f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (badgeSymbol == "API") {
                    Text(
                        "API",
                        color = ACyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .border(1.dp, ACyan.copy(alpha = 0.5f), CircleShape)
                            .background(ACyan.copy(alpha = 0.14f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                } else {
                    Text(badgeSymbol, color = AGreenBright, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Type:", color = AMuted, fontSize = 10.sp)
                    Text(node.type, color = AText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Status:", color = AMuted, fontSize = 10.sp)
                    Text(node.status, color = AGreenBright, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Tag:", color = AMuted, fontSize = 10.sp)
                    Text(
                        if (node.enabled) node.tag else "Off",
                        color = AMint,
                        fontSize = 9.sp,
                        modifier = Modifier
                            .background(AGreen.copy(alpha = 0.15f), CircleShape)
                            .border(1.dp, AGreenBright.copy(alpha = 0.3f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolbarIcon(icon: String, active: Boolean, onClick: () -> Unit) {
    Text(
        icon,
        color = if (active) AGreenBright else AMuted,
        fontSize = 14.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 4.dp)
    )
}

@Composable
private fun AgentsScreen(
    profiles: List<AgentOSWorkspaceStore.AgentProfile>,
    default: String,
    teamPresets: List<AgentOSTeamPreset>,
    readiness: AgentOSTeamReadiness.Report,
    onEdit: (AgentOSWorkspaceStore.AgentProfile) -> Unit,
    onToggle: (AgentOSWorkspaceStore.AgentProfile, Boolean) -> Unit,
    onDefault: (String) -> Unit,
    onMessage: (AgentOSWorkspaceStore.AgentProfile) -> Unit,
    onRunTeam: (AgentOSTeamPreset) -> Unit,
    onOpenProviderSettings: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageHeading(
            "AUTONOMOUS AGENTS",
            "Agents",
            "Одиночные профили работают через один AgentLoopEngine. Ниже — тестовые комбинации для мультиэкспертного Совета ИИ."
        )
        profiles.forEach { profile ->
            OsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(8.dp).background(if (profile.enabled) AGreenBright else AMuted, CircleShape))
                            Text(profile.name, color = AText, fontWeight = FontWeight.Bold)
                        }
                        Text(profile.description, color = AMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = profile.enabled, onCheckedChange = { onToggle(profile, it) })
                }
                Text(
                    "Model: ${profile.modelOverride.ifBlank { "default" }} · Temp: ${profile.temperature}",
                    color = AMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onEdit(profile) }, modifier = Modifier.weight(1f)) { Text("Настроить", color = AMint) }
                    OutlinedButton(onClick = { onMessage(profile) }, enabled = profile.enabled, modifier = Modifier.weight(1f)) {
                        Text("Message Agent", color = AMint)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = default == profile.id, onClick = { onDefault(profile.id) })
                    Text("Профиль по умолчанию", color = AMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Divider(color = ABorder)
        PageHeading(
            "TEAM PRESETS",
            "Готовые комбинации",
            "В каждой комбинации три экспертных слота работают независимо, затем обмениваются критикой; четвёртый слот сводит ответы в итог."
        )
        OsCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (readiness.isReady) "Конфигурация подходит для запуска" else "Требуется настройка провайдеров",
                        color = if (readiness.isReady) AGreenBright else AAmber,
                        fontWeight = FontWeight.Bold
                    )
                    Text(readiness.summary, color = AMuted, style = MaterialTheme.typography.bodySmall)
                }
                StatusPill(if (readiness.isReady) "READY" else "SETUP")
            }
            if (!readiness.isReady) {
                OutlinedButton(onClick = onOpenProviderSettings, modifier = Modifier.fillMaxWidth()) {
                    Text("Настроить AI-провайдеры", color = AMint)
                }
            }
        }
        teamPresets.forEach { preset ->
            OsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(preset.name, color = AText, fontWeight = FontWeight.Bold)
                        Text(preset.description, color = AMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    StatusPill(if (readiness.isReady) "READY" else "SETUP")
                }
                Text(
                    "Глубокий анализ · 3 эксперта + координатор · " +
                        if (preset.webSearch && !readiness.isLocalOnlyEnabled) "поиск включён"
                        else if (preset.webSearch) "поиск выключен Local Only" else "без веб-поиска",
                    color = AGreenBright,
                    style = MaterialTheme.typography.labelSmall
                )
                preset.roles.sortedBy { it.providerSlot }.forEach { role ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Text(
                            "ИИ №${role.providerSlot}",
                            color = if (role.providerSlot == 4) AAmber else AMint,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Column(Modifier.weight(1f)) {
                            Text(role.title, color = AText, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                            Text(role.responsibility, color = AMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text(
                    "До ${preset.maxModelCalls} запросов к моделям · каждый может тарифицироваться",
                    color = AAmber,
                    style = MaterialTheme.typography.labelSmall
                )
                Button(
                    onClick = { onRunTeam(preset) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = readiness.isReady,
                    colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))
                ) {
                    Text("Посмотреть и запустить")
                }
            }
        }
        Text(
            "Временные системные роли передаются только в текущий запуск. Сохранённые роли, API-ключи и настройки провайдеров не перезаписываются.",
            color = AMuted,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun IntegrationsScreen(
    context: Context,
    hooks: List<AgentOSWorkspaceStore.CustomIntegration>,
    onManageModels: () -> Unit,
    onManageAgent: () -> Unit,
    onAdd: () -> Unit,
    onToggle: (AgentOSWorkspaceStore.CustomIntegration, Boolean) -> Unit,
    onDelete: (AgentOSWorkspaceStore.CustomIntegration) -> Unit,
    onTest: (AgentOSWorkspaceStore.CustomIntegration) -> Unit
) {
    val settings = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val agentPrefs = remember { context.getSharedPreferences("agent_prefs", Context.MODE_PRIVATE) }
    val ready = (0..3).map { i -> !settings.getString("url$i", "").isNullOrBlank() && !settings.getString("model$i", "").isNullOrBlank() }
    val models = (0..3).map { i -> settings.getString("model$i", "").orEmpty() }
    val roles = listOf("Основной эксперт", "Независимый эксперт", "Аудитор доказательств", "Координатор")

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Integrations", color = AText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${ready.count { it } + hooks.count { it.enabled }} connected · ${ready.count { !it } + hooks.count { !it.enabled }} available", color = AMuted, style = MaterialTheme.typography.labelSmall)
            }
            Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) {
                Text("+ Webhook")
            }
        }

        OsCard {
            EnergyBridgeBanner("AI", "OS", connected = ready.any { it })
            Text("${ready.count { it }} из 4 AI-слотов настроено", color = AText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            ready.forEachIndexed { i, configured ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (configured) AGreenBright else AAmber, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(roles[i], color = AText, fontWeight = FontWeight.SemiBold)
                        Text(if (configured) models[i] else "URL или модель не настроены", color = AMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    StatusPill(if (configured) "Configured" else "Missing")
                }
            }
            Button(
                onClick = onManageModels,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))
            ) { Text("Настроить AI-провайдеры") }
        }

        OsCard {
            val mcpSummary = AgentOSWorkspaceStore.getMcpSummary(context)
            EnergyBridgeBanner("MC", "AG", connected = mcpSummary.startsWith("Последнее подключение:"))
            Text("Autonomous Agent · MCP", color = AText, fontWeight = FontWeight.Bold)
            Text("Модель: ${agentPrefs.getString("model", "").orEmpty().ifBlank { "не настроена" }}", color = AMuted, style = MaterialTheme.typography.bodySmall)
            Text(mcpSummary, color = AMuted, style = MaterialTheme.typography.bodySmall)
            Text("Показывается последнее успешное подключение, а не текущее online-состояние.", color = AMuted, style = MaterialTheme.typography.labelSmall)
            OutlinedButton(onClick = onManageAgent, modifier = Modifier.fillMaxWidth()) { Text("Настройки MCP и резервной модели", color = AMint) }
        }

        if (hooks.isEmpty()) EmptyState("Webhook не добавлены", "Добавьте HTTPS endpoint. Проверка отправит HEAD, вызов из агента требует подтверждения.")
        hooks.forEach { hook ->
            OsCard {
                EnergyBridgeBanner(hook.name.take(2).uppercase(), "WH", connected = hook.enabled)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(hook.name, color = AText, fontWeight = FontWeight.Bold)
                        Text(hook.url, color = AMuted, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(checked = hook.enabled, onCheckedChange = { onToggle(hook, it) })
                }
                Text(
                    "Последняя проверка: ${hook.lastStatus}" + if (hook.lastLatencyMs >= 0) " · ${hook.lastLatencyMs} ms" else "",
                    color = AMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onTest(hook) }, modifier = Modifier.weight(1f)) { Text("Test webhook", color = AMint) }
                    TextButton(onClick = { onDelete(hook) }) { Text("Удалить", color = ARed) }
                }
            }
        }
    }
}

@Composable
private fun EnergyBridgeBanner(leftLabel: String, rightLabel: String, connected: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(82.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF0D1B13), Color(0xFF0B2216), Color(0xFF0A1610))))
            .border(1.dp, AGreenBright.copy(alpha = 0.22f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.matchParentSize()) {
            val step = 10.dp.toPx()
            var x = step
            while (x < size.width) {
                var y = step
                while (y < size.height) {
                    drawCircle(AGreenBright.copy(alpha = 0.22f), radius = 1.dp.toPx(), center = Offset(x, y))
                    y += step
                }
                x += step
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .size(42.dp)
                    .background(Color(0xFF191D1B), RoundedCornerShape(12.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) { Text(leftLabel, color = AMint, fontWeight = FontWeight.Bold, fontSize = 13.sp) }

            Box(
                Modifier
                    .width(46.dp)
                    .height(3.dp)
                    .background(if (connected) AGreenBright else Color.White.copy(alpha = 0.2f), CircleShape)
            )

            Box(
                Modifier
                    .size(42.dp)
                    .background(Color(0xFF191D1B), RoundedCornerShape(12.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) { Text(rightLabel, color = AGreenBright, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun TaskDialog(
    existing: AgentOSWorkspaceStore.TaskItem?,
    profiles: List<AgentOSWorkspaceStore.AgentProfile>,
    default: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Int) -> Unit
) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var prompt by remember(existing?.id) { mutableStateOf(existing?.prompt ?: "") }
    var agent by remember(existing?.id) { mutableStateOf(existing?.agentId ?: default) }
    var priority by remember(existing?.id) { mutableStateOf(existing?.priority ?: "Normal") }
    var mode by remember(existing?.id) { mutableIntStateOf(existing?.mode ?: 3) }
    val modeOptions = listOf(
        0 to "Быстрый",
        1 to "Совет",
        2 to "Проверка",
        3 to "Глубокий",
        4 to "Автовыбор"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Новая задача" else "Редактирование задачи") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                OutlinedTextField(
                    title,
                    { title = it.take(120) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Название") },
                    singleLine = true,
                    colors = osFieldColors()
                )
                OutlinedTextField(
                    prompt,
                    { prompt = it.take(100000) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    label = { Text("Описание") },
                    minLines = 4,
                    colors = osFieldColors()
                )
                Text("Профиль агента", color = AMuted, style = MaterialTheme.typography.labelSmall)
                if (profiles.isEmpty()) {
                    Text("Нет включённых профилей. Включите профиль на вкладке Agent.", color = AAmber)
                } else {
                    profiles.forEach { profile ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = agent == profile.id, onClick = { agent = profile.id })
                            Text(profile.name, color = AText)
                        }
                    }
                }
                if (profiles.none { it.id == agent }) {
                    Text("Выбранный профиль выключен. При желании выберите доступный.", color = AAmber, style = MaterialTheme.typography.bodySmall)
                }
                Text("Приоритет", color = AMuted, style = MaterialTheme.typography.labelSmall)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Low", "Normal", "High", "Urgent").forEach { value ->
                        FilterChip(
                            selected = priority == value,
                            onClick = { priority = value },
                            label = { Text(value) }
                        )
                    }
                }
                Text("Режим AI Council", color = AMuted, style = MaterialTheme.typography.labelSmall)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    modeOptions.forEach { (value, label) ->
                        FilterChip(
                            selected = mode == value,
                            onClick = { mode = value },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank() || prompt.isNotBlank(), onClick = {
                onSave(title.ifBlank { prompt.take(60) }, prompt.ifBlank { title }, agent, priority, mode)
            }) { Text(if (existing == null) "Создать" else "Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun NodeDialog(
    existing: AgentOSWorkspaceStore.PipelineNode?,
    count: Int,
    locked: Boolean,
    onDismiss: () -> Unit,
    onSave: (AgentOSWorkspaceStore.PipelineNode) -> Unit,
    onDelete: (String) -> Unit
) {
    var code by remember(existing?.id) { mutableStateOf(existing?.code ?: "OUT-NODE-${count + 1}") }
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "Новый узел") }
    var type by remember(existing?.id) { mutableStateOf(existing?.type ?: "Data Analysis") }
    var stage by remember(existing?.id) { mutableStateOf(existing?.stage ?: "Agent") }
    var status by remember(existing?.id) { mutableStateOf(existing?.status ?: "In progress") }
    var tag by remember(existing?.id) { mutableStateOf(existing?.tag ?: "Active") }
    var enabled by remember(existing?.id) { mutableStateOf(existing?.enabled ?: true) }
    var payload by remember(existing?.id) { mutableStateOf(existing?.payload ?: "{\n  \"route\": \"council\"\n}") }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Новый узел pipeline" else "Node Inspector: ${existing.code}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedTextField(code, { code = it.take(40) }, label = { Text("Code") }, singleLine = true, colors = osFieldColors())
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name") }, singleLine = true, colors = osFieldColors())
                OutlinedTextField(type, { type = it.take(60) }, label = { Text("Type") }, singleLine = true, colors = osFieldColors())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Trigger", "Agent", "Api", "Condition", "Output").forEach { value ->
                        FilterChip(selected = stage == value, onClick = { stage = value }, label = { Text(value) })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("In progress", "Completed", "Paused").forEach { value ->
                        FilterChip(selected = status == value, onClick = { status = value }, label = { Text(value) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                    Spacer(Modifier.width(8.dp))
                    Text("Узел включён", color = AText)
                }
                OutlinedTextField(payload, { payload = it.take(4000) }, label = { Text("JSON payload") }, minLines = 3, colors = osFieldColors())
            }
        },
        confirmButton = {
            TextButton(enabled = !locked, onClick = {
                try {
                    JSONObject(payload)
                    onSave(
                        AgentOSWorkspaceStore.PipelineNode(
                            id = existing?.id ?: ("node-" + UUID.randomUUID().toString().take(8)),
                            code = code.trim(),
                            name = name.trim(),
                            type = type.trim(),
                            stage = stage,
                            status = status,
                            tag = tag,
                            enabled = enabled,
                            payload = payload,
                            order = existing?.order ?: count
                        )
                    )
                } catch (_: Exception) {
                    Toast.makeText(context, "Некорректный JSON payload", Toast.LENGTH_SHORT).show()
                }
            }) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (existing != null && !locked) TextButton(onClick = { onDelete(existing.id) }) { Text("Удалить", color = ARed) }
                TextButton(onClick = onDismiss) { Text("Закрыть") }
            }
        }
    )
}

@Composable
private fun AgentDialog(
    profile: AgentOSWorkspaceStore.AgentProfile,
    onDismiss: () -> Unit,
    onSave: (AgentOSWorkspaceStore.AgentProfile) -> Unit
) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var description by remember(profile.id) { mutableStateOf(profile.description) }
    var systemPrompt by remember(profile.id) { mutableStateOf(profile.systemPrompt) }
    var modelOverride by remember(profile.id) { mutableStateOf(profile.modelOverride) }
    var temperature by remember(profile.id) { mutableFloatStateOf(profile.temperature) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройка: ${profile.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Имя") }, singleLine = true, colors = osFieldColors())
                OutlinedTextField(description, { description = it.take(200) }, label = { Text("Описание") }, colors = osFieldColors())
                OutlinedTextField(modelOverride, { modelOverride = it.take(100) }, label = { Text("Model override (опц.)") }, singleLine = true, colors = osFieldColors())
                OutlinedTextField(systemPrompt, { systemPrompt = it.take(4000) }, label = { Text("System prompt") }, minLines = 3, colors = osFieldColors())
                Text("Temperature: ${"%.1f".format(temperature)}", color = AMuted, style = MaterialTheme.typography.labelSmall)
                Slider(value = temperature, onValueChange = { temperature = it }, valueRange = 0f..1f)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(profile.copy(name = name, description = description, systemPrompt = systemPrompt, modelOverride = modelOverride, temperature = temperature))
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun AgentMessageDialog(
    profile: AgentOSWorkspaceStore.AgentProfile,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit
) {
    var prompt by remember(profile.id) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Message ${profile.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(profile.description, color = AMuted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(prompt, { prompt = it.take(100000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp), label = { Text("Задача для агента") }, minLines = 4, colors = osFieldColors())
            }
        },
        confirmButton = { TextButton(enabled = prompt.isNotBlank(), onClick = { onSend(prompt.trim()) }) { Text("Запустить агента") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun AgentOSTeamRunDialog(
    preset: AgentOSTeamPreset,
    readiness: AgentOSTeamReadiness.Report,
    onDismiss: () -> Unit,
    onOpenProviderSettings: () -> Unit,
    onRun: (String) -> Unit
) {
    var task by rememberSaveable(preset.id) { mutableStateOf(preset.sampleTask) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Тест комбинации: ${preset.name}") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(preset.description, color = AMuted, style = MaterialTheme.typography.bodySmall)
                Text("Последовательность ролей", color = AText, fontWeight = FontWeight.Bold)
                preset.roles.sortedBy { it.providerSlot }.forEach { role ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("ИИ №${role.providerSlot} · ${role.title}", color = if (role.providerSlot == 4) AAmber else AMint, fontWeight = FontWeight.SemiBold)
                        Text(role.responsibility, color = AMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Divider(color = ABorder)
                Text("Тестовая задача — её можно изменить", color = AText, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = task,
                    onValueChange = { task = it.take(16000) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 5,
                    maxLines = 9,
                    colors = osFieldColors()
                )
                Text(
                    "Режим: Глубокий анализ · 3 независимых ответа → до 3 циклических проверок → координатор.",
                    color = AGreenBright,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Максимум: ${preset.maxModelCalls} обращений к моделям (3 эксперта + 3 критики + итог). При ошибке отдельные этапы могут быть пропущены. Запросы могут тарифицироваться.",
                    color = AAmber,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Каждый слот получает собственную временную system-инструкцию поверх сохранённой роли. После запуска настройки остаются прежними.",
                    color = AMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                Divider(color = ABorder)
                Text(
                    if (readiness.isReady) "Конфигурация: 4/4 URL и моделей · статические ограничения соблюдены."
                    else "Запуск заблокирован до устранения ограничений:",
                    color = if (readiness.isReady) AGreenBright else AAmber,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    readiness.summary,
                    color = if (readiness.isReady) AMuted else AAmber,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Это проверка настроек, а не сетевой тест: доступность endpoint и правильность API-ключа проверяются отдельно кнопкой проверки провайдера.",
                    color = AMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    "Отметка «бесплатный» берётся из настроек пользователя и не подтверждает тариф или отсутствие оплаты.",
                    color = AMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                if (preset.webSearch && !readiness.isLocalOnlyEnabled) {
                    Text(
                        "Для этой комбинации дополнительно включён веб-поиск; у поискового провайдера могут быть отдельные лимиты и расходы.",
                        color = AAmber,
                        style = MaterialTheme.typography.labelSmall
                    )
                } else if (preset.webSearch) {
                    Text(
                        "Веб-поиск выключен: активен режим «Только локальные ИИ».",
                        color = AMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = task.isNotBlank() && readiness.isReady, onClick = { onRun(task.trim()) }) {
                Text("Запустить через Совет ИИ")
            }
        },
        dismissButton = {
            Row {
                if (!readiness.isReady) {
                    TextButton(onClick = onOpenProviderSettings) { Text("Настроить", color = AMint) }
                }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        }
    )
}

@Composable
private fun WebhookDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый HTTPS webhook") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("Name") }, colors = osFieldColors())
                OutlinedTextField(url, { url = it.take(1000) }, modifier = Modifier.fillMaxWidth(), label = { Text("HTTPS URL") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), colors = osFieldColors())
                Text("Проверка отправит HEAD. Передача данных через POST требует подтверждения.", color = AMuted, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank() && url.startsWith("https://"), onClick = { onSave(name, url) }) { Text("Добавить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun ConsoleDialog(
    logs: List<AgentOSWorkspaceStore.ConsoleEntry>,
    serverRunning: Boolean,
    serverLabel: String,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
    onCommand: (String) -> String
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("ALL") }
    var result by remember { mutableStateOf("") }
    val filtered = logs.filter { filter == "ALL" || it.level.equals(filter, ignoreCase = true) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF070D09)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF0A120D)).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(">_", color = AGreenBright, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            Text("AgentOS Console", color = AText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Surface(
                                color = if (serverRunning) AGreen.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, if (serverRunning) AGreenBright.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f))
                            ) {
                                Text(
                                    serverLabel,
                                    color = if (serverRunning) AGreenBright else AMuted,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text("edge-runtime · Local ServerSocket / Termux proxy", color = AMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(filtered.joinToString("\n") { "[${formatTime(it.at)}] [${it.level}] ${it.message}" }))
                            Toast.makeText(context, "Логи скопированы", Toast.LENGTH_SHORT).show()
                        }) { Text("Copy", color = AMint, fontSize = 12.sp) }
                        TextButton(onClick = onClear) { Text("Clear", color = AMuted, fontSize = 12.sp) }
                        HeaderIconBtn("✕", onClick = onDismiss)
                    }
                }

                // Filter Chips
                Row(Modifier.fillMaxWidth().background(Color(0xFF09100B)).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL", "INFO", "SERVER", "WARN").forEach { lvl ->
                        FilterChip(selected = filter == lvl, onClick = { filter = lvl }, label = { Text(lvl, fontSize = 11.sp) })
                    }
                }

                // Terminal Output
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    filtered.takeLast(60).forEach { entry ->
                        val lvlColor = when (entry.level.uppercase()) {
                            "WARN" -> AAmber
                            "SERVER" -> ACyan
                            "COMMAND" -> AText
                            else -> AGreenBright
                        }
                        Text(
                            "[${formatTime(entry.at)}] ${entry.level.padEnd(7)} ${entry.message}",
                            color = lvlColor,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp
                        )
                    }
                    if (result.isNotBlank()) {
                        Divider(color = ABorder, modifier = Modifier.padding(vertical = 4.dp))
                        Text(result, color = AText, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                }

                // Quick CLI Chips
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(Color(0xFF09100B)).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("help", "server init", "server start", "server stop", "export server.js", "status").forEach { cmd ->
                        AssistChip(
                            onClick = { result = onCommand(cmd) },
                            label = { Text(cmd, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = AMint) }
                        )
                    }
                }

                // CLI Input
                Row(
                    Modifier.fillMaxWidth().background(ABackground).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("$ server init...", fontFamily = FontFamily.Monospace, color = AMuted) },
                        singleLine = true,
                        colors = osFieldColors()
                    )
                    Button(
                        onClick = { if (input.isNotBlank()) { result = onCommand(input); input = "" } },
                        colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))
                    ) { Text("Run", fontFamily = FontFamily.Monospace) }
                }
            }
        }
    }
}

@Composable
private fun CommandDialog(
    entries: List<AiChatEntry>,
    subtitle: String,
    onNewThread: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = ABackground) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Top Header
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("AI Command Center", color = AText, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        Text(subtitle, color = AMuted, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HeaderIconBtn("✎", onClick = onNewThread)
                        HeaderIconBtn("✕", onClick = onDismiss)
                    }
                }
                Divider(color = ABorder)

                // Quick Prompt Chips
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("run pipeline", "status", "connect mcp", "add task: Audit Q4 metrics").forEach { cmd ->
                        AssistChip(
                            onClick = { onSubmit(cmd) },
                            label = { Text(cmd, fontSize = 11.sp, color = AMint) }
                        )
                    }
                }

                // Chat Thread
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    entries.forEach { msg ->
                        var expanded by remember(msg.id) { mutableStateOf(false) }
                        if (msg.isUser) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                Surface(
                                    color = Color(0xFF1A221D),
                                    shape = RoundedCornerShape(16.dp, 4.dp, 16.dp, 16.dp),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                                    modifier = Modifier.widthIn(max = 290.dp)
                                ) {
                                    Text(msg.text, color = AText, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier.size(24.dp).background(AGreenBright, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) { Text("✦", color = Color(0xFF052012), fontSize = 12.sp, fontWeight = FontWeight.Bold) }

                                Surface(
                                    color = Color(0xFF101F16),
                                    shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp),
                                    border = BorderStroke(1.dp, AGreenBright.copy(alpha = 0.25f)),
                                    modifier = Modifier.weight(1f, fill = false).widthIn(max = 310.dp)
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(msg.text, color = AText, fontSize = 13.sp)
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Surface(
                                                color = AGreen.copy(alpha = 0.18f),
                                                shape = CircleShape,
                                                border = BorderStroke(1.dp, AGreenBright.copy(alpha = 0.35f))
                                            ) {
                                                Text("LOCAL ROUTER", color = AGreenBright, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                            }
                                            if (msg.reasoning.isNotEmpty()) {
                                                Text(
                                                    if (expanded) "Скрыть детали" else "Детали",
                                                    color = AMuted,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.clickable { expanded = !expanded }
                                                )
                                            }
                                            Spacer(Modifier.weight(1f))
                                            Text(
                                                "Copy",
                                                color = AMuted,
                                                fontSize = 10.sp,
                                                modifier = Modifier.clickable {
                                                    clipboard.setText(AnnotatedString(msg.text))
                                                    Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        }
                                        AnimatedVisibility(visible = expanded) {
                                            Column(
                                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Divider(color = ABorder)
                                                msg.reasoning.forEach { step ->
                                                    Text(step, color = AMint.copy(alpha = 0.85f), fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Input Bar
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.take(10000) },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Type a command or ask your agents...", color = AMuted, fontSize = 13.sp) },
                        singleLine = true,
                        colors = osFieldColors(),
                        shape = RoundedCornerShape(16.dp)
                    )
                    Button(
                        onClick = { if (input.isNotBlank()) { onSubmit(input); input = "" } },
                        enabled = input.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012)),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("➤", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun NoticeDialog(notices: List<AgentOSWorkspaceStore.Notice>, onDismiss: () -> Unit, onReadAll: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Уведомления") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (notices.isEmpty()) Text("Пока нет уведомлений", color = AMuted)
                notices.take(25).forEach { notice ->
                    OsCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(notice.title, modifier = Modifier.weight(1f), color = AText, fontWeight = FontWeight.Bold)
                            if (notice.unread) Box(Modifier.size(7.dp).background(AGreenBright, CircleShape))
                        }
                        Text(notice.message, color = AMuted, style = MaterialTheme.typography.bodySmall)
                        Text(formatTime(notice.at), color = AMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onReadAll) { Text("Прочитать все") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}


private data class AgentOSProviderDraft(
    val endpoint: String,
    val model: String,
    val role: String,
    val freeProvider: Boolean,
    val apiKey: String,
    val hasStoredKey: Boolean,
    val clearStoredKey: Boolean = false
)

@Composable
private fun ProviderSettingsDialog(context: Context, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val roles = listOf("Основной эксперт", "Независимый эксперт", "Аудитор доказательств", "Координатор")
    var drafts by remember {
        mutableStateOf((0..3).map { index ->
            AgentOSProviderDraft(
                endpoint = prefs.getString("url$index", "").orEmpty(),
                model = prefs.getString("model$index", "").orEmpty(),
                role = prefs.getString("expertRole$index", roles[index]).orEmpty(),
                freeProvider = prefs.getBoolean("freeProvider$index", false),
                apiKey = "",
                hasStoredKey = !prefs.getString("key$index", "").isNullOrEmpty()
            )
        })
    }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    fun update(index: Int, transform: (AgentOSProviderDraft) -> AgentOSProviderDraft) {
        drafts = drafts.toMutableList().also { it[index] = transform(it[index]) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.94f),
            shape = RoundedCornerShape(20.dp),
            color = ABackground,
            border = BorderStroke(1.dp, ABorder)
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("AI-провайдеры", color = AText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text("Четыре слота · ключи не отображаются", color = AMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = onDismiss) { Text("Закрыть") }
                }
                Divider(color = ABorder)
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    drafts.forEachIndexed { index, draft ->
                        OsCard {
                            Text("Слот ${index + 1} · ${roles[index]}", color = AGreenBright, fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = draft.endpoint,
                                onValueChange = { value -> update(index) { it.copy(endpoint = value.take(500)) } },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("API endpoint") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                singleLine = true,
                                colors = osFieldColors()
                            )
                            OutlinedTextField(
                                value = draft.model,
                                onValueChange = { value -> update(index) { it.copy(model = value.take(160)) } },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Модель") },
                                singleLine = true,
                                colors = osFieldColors()
                            )
                            OutlinedTextField(
                                value = draft.role,
                                onValueChange = { value -> update(index) { it.copy(role = value.take(100)) } },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Роль эксперта") },
                                singleLine = true,
                                colors = osFieldColors()
                            )
                            OutlinedTextField(
                                value = draft.apiKey,
                                onValueChange = { value -> update(index) { it.copy(apiKey = value.take(1000)) } },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(if (draft.hasStoredKey) "Новый API-ключ (пусто — оставить сохранённый)" else "API-ключ") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                colors = osFieldColors()
                            )
                            if (draft.hasStoredKey) Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = draft.clearStoredKey,
                                    onCheckedChange = { checked -> update(index) { it.copy(clearStoredKey = checked) } }
                                )
                                Text("Удалить сохранённый ключ", color = AMuted, style = MaterialTheme.typography.bodySmall)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = draft.freeProvider,
                                    onCheckedChange = { checked -> update(index) { it.copy(freeProvider = checked) } }
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Бесплатный провайдер", color = AMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Text(
                        "Пустое поле ключа не удаляет секрет. Новый ключ записывается через прежний Android Keystore alias.",
                        color = AMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (error.isNotBlank()) Text(error, color = ARed, style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Отмена") }
                    Button(
                        onClick = {
                            saving = true
                            error = ""
                            try {
                                AgentOSSettingsWriter.saveProviderSlots(
                                    context,
                                    drafts.map { it.endpoint }.toTypedArray(),
                                    drafts.map { it.model }.toTypedArray(),
                                    drafts.map { it.role }.toTypedArray(),
                                    BooleanArray(4) { drafts[it].freeProvider },
                                    drafts.map { it.apiKey }.toTypedArray(),
                                    BooleanArray(4) { drafts[it].clearStoredKey }
                                )
                                saving = false
                                onSaved()
                            } catch (failure: Exception) {
                                saving = false
                                error = failure.message ?: "Не удалось сохранить настройки провайдеров."
                            }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !saving
                    ) { Text(if (saving) "Сохраняю…" else "Сохранить") }
                }
            }
        }
    }
}

@Composable
private fun AgentConnectionSettingsDialog(context: Context, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val prefs = remember { context.getSharedPreferences("agent_prefs", Context.MODE_PRIVATE) }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", "https://api.openai.com/v1").orEmpty()) }
    var model by remember { mutableStateOf(prefs.getString("model", "").orEmpty()) }
    var apiKey by remember { mutableStateOf("") }
    var hasApiKey by remember { mutableStateOf(!prefs.getString("s_api", "").isNullOrEmpty()) }
    var clearApiKey by remember { mutableStateOf(false) }
    var mcpUrl by remember { mutableStateOf(prefs.getString("mcp_url", "").orEmpty()) }
    var mcpToken by remember { mutableStateOf("") }
    var hasMcpToken by remember { mutableStateOf(!prefs.getString("s_mcp", "").isNullOrEmpty()) }
    var clearMcpToken by remember { mutableStateOf(false) }
    var maxSteps by remember { mutableStateOf(prefs.getString("max_steps", "8").orEmpty()) }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Резервная модель и MCP") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Резервная конфигурация агента", color = AGreenBright, fontWeight = FontWeight.Bold)
                OutlinedTextField(endpoint, { endpoint = it.take(500) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("API endpoint") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true, colors = osFieldColors())
                OutlinedTextField(model, { model = it.take(160) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Модель") }, singleLine = true, colors = osFieldColors())
                OutlinedTextField(apiKey, { apiKey = it.take(1000) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (hasApiKey) "Новый API-ключ (пусто — оставить старый)" else "API-ключ") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, colors = osFieldColors())
                if (hasApiKey) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(clearApiKey, { clearApiKey = it })
                    Text("Удалить резервный API-ключ", color = AMuted, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(maxSteps, { maxSteps = it.filter { ch -> ch.isDigit() }.take(2) },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Максимум шагов (1–20)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, colors = osFieldColors())
                Divider(color = ABorder)
                Text("MCP", color = AGreenBright, fontWeight = FontWeight.Bold)
                OutlinedTextField(mcpUrl, { mcpUrl = it.take(1000) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("MCP endpoint") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true, colors = osFieldColors())
                OutlinedTextField(mcpToken, { mcpToken = it.take(1000) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (hasMcpToken) "Новый MCP token (пусто — оставить старый)" else "MCP token") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, colors = osFieldColors())
                if (hasMcpToken) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(clearMcpToken, { clearMcpToken = it })
                    Text("Удалить сохранённый MCP token", color = AMuted, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "Параметры сохраняются в совместимом хранилище. Фоновый AgentOS пока не запускает MCP-инструменты: доступны calculator, web_search и read_url.",
                    color = AMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                if (error.isNotBlank()) Text(error, color = ARed, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    AgentOSSettingsWriter.saveAgentSettings(
                        context, endpoint, model, apiKey, clearApiKey,
                        mcpUrl, mcpToken, clearMcpToken, maxSteps.toIntOrNull() ?: 8
                    )
                    onSaved()
                } catch (failure: Exception) {
                    error = failure.message ?: "Не удалось сохранить настройки агента."
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun SettingsDialog(
    profiles: List<AgentOSWorkspaceStore.AgentProfile>,
    defaultAgent: String,
    onDismiss: () -> Unit,
    onDefault: (String) -> Unit,
    onOpenApi: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Workspace settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Профиль агента по умолчанию", color = AMuted)
                profiles.forEach { profile ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = defaultAgent == profile.id, onClick = { onDefault(profile.id) }, enabled = profile.enabled)
                        Text(profile.name, color = AText)
                    }
                }
                Divider(color = ABorder)
                Text("API-ключи остаются в настройках AI Council и Android Keystore.", color = AMuted, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onOpenApi) { Text("Настройки API") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}

private fun executeAiCommand(
    raw: String,
    context: Context,
    activity: AgentOSWorkspaceActivity,
    refresh: () -> Unit,
    openMcpSettings: () -> Unit
): String {
    val text = raw.trim()
    val lower = text.lowercase()
    AgentOSWorkspaceStore.appendConsole(context, "COMMAND", text)
    return when {
        lower.startsWith("add task:") || lower.startsWith("создай задачу:") -> {
            val prompt = text.substringAfter(':').trim()
            if (prompt.isBlank()) "После двоеточия укажите текст."
            else {
                val id = AgentOSWorkspaceStore.addTask(context, prompt.take(90), prompt, AgentOSWorkspaceStore.getDefaultAgent(context), "Normal", 3)
                refresh()
                "Добавлено в очередь: $id. Запуск не начат."
            }
        }
        lower.startsWith("run pipeline:") || lower.startsWith("запусти pipeline:") -> {
            val prompt = text.substringAfter(':').trim()
            if (prompt.isBlank()) "Укажите задачу после двоеточия."
            else { activity.runCouncil(prompt, 3, "", true); "Задача передана в AI Council (режим «Глубокий анализ»)." }
        }
        lower == "run pipeline" -> {
            val next = AgentOSWorkspaceStore.getTasks(context).firstOrNull { it.status == "Queued" || it.status == "Paused" }
            if (next == null) "В очереди нет задач."
            else { activity.runCouncil(next.prompt, next.mode, next.id, true); "Запущено ${next.id}." }
        }
        lower.startsWith("run task:") -> {
            val id = text.substringAfter(':').trim()
            val item = AgentOSWorkspaceStore.getTask(context, id)
            if (item == null) "Задача не найдена."
            else { activity.runCouncil(item.prompt, item.mode, item.id, true); "Запущена задача $id." }
        }
        lower.contains("connect mcp") || lower.contains("подключи mcp") -> {
            openMcpSettings()
            "Открыты настройки MCP внутри AgentOS."
        }
        lower == "status" -> AgentOSWorkspaceStore.statusJson(context)
        else -> {
            val profile = AgentOSWorkspaceStore.getDefaultAgent(context)
            val id = AgentOSWorkspaceStore.addTask(context, text.take(90), text, profile, "Normal", 3)
            refresh()
            "Задача $id добавлена для профиля $profile. Запустите её через очередь."
        }
    }
}

private fun executeConsoleCommand(
    raw: String,
    context: Context,
    activity: AgentOSWorkspaceActivity,
    refresh: () -> Unit,
    serverState: (Boolean, String) -> Unit,
    export: (String) -> Unit
): String {
    val command = raw.trim()
    val lower = command.lowercase()
    AgentOSWorkspaceStore.appendConsole(context, "COMMAND", command)
    return when {
        lower.isBlank() -> "Введите help."
        lower == "help" -> """
help | status | tasks | agents | pipeline
add task: <text> | run task: <id> | run pipeline: <text>
server init | server start | server stop | server token | server rotate | health
export server.js | export pipeline | clear
        """.trimIndent()
        lower == "status" -> "HTTP: ${if (activity.serverRunning()) "RUNNING" else "STOPPED"} · 127.0.0.1:${activity.serverPort()}\n${AgentOSWorkspaceStore.statusJson(context)}"
        lower == "tasks" -> AgentOSWorkspaceStore.getTasks(context).joinToString("\n") { "${it.id} · ${it.status} · ${it.title}" }.ifBlank { "Очередь пуста." }
        lower == "agents" -> AgentOSWorkspaceStore.getProfiles(context).joinToString("\n") { "${it.id} · ${it.name} · enabled=${it.enabled} · temp=${it.temperature}" }
        lower == "pipeline" -> AgentOSWorkspaceStore.getNodes(context).joinToString("\n") { "${it.order + 1}. ${it.code} · ${it.stage} · ${it.status}" }
        lower.startsWith("add task:") -> {
            val prompt = command.substringAfter(':').trim()
            if (prompt.isBlank()) "Использование: add task: <текст>"
            else {
                val id = AgentOSWorkspaceStore.addTask(context, prompt.take(80), prompt)
                refresh()
                "Добавлено: $id"
            }
        }
        lower.startsWith("run task:") -> {
            val id = command.substringAfter(':').trim()
            val item = AgentOSWorkspaceStore.getTask(context, id)
            if (item == null) "Задача не найдена."
            else { activity.runCouncil(item.prompt, item.mode, item.id, true); "Запущена $id" }
        }
        lower.startsWith("run pipeline:") -> {
            val prompt = command.substringAfter(':').trim()
            if (prompt.isBlank()) "Использование: run pipeline: <текст>"
            else { activity.runCouncil(prompt, 3, "", true); "Задача передана в AI Council (режим «Глубокий анализ»)." }
        }
        lower == "server init" -> {
            AgentOSWorkspaceStore.setServerInitialized(context, true)
            AgentOSWorkspaceStore.getOrCreateServerToken(context)
            "Маршруты защищены Bearer-токеном: /v1/status, /v1/tasks, /v1/agents, POST /v1/tasks, POST /v1/pipeline/run, POST /v1/agents/ask, DELETE /v1/tasks/:id. /health остаётся открытым. Выполните server start."
        }
        lower == "server start" -> {
            AgentOSWorkspaceStore.setServerInitialized(context, true)
            AgentOSWorkspaceStore.getOrCreateServerToken(context)
            val ok = activity.startServer()
            val message = if (ok) "ONLINE :${activity.serverPort()}" else "ERR: ${activity.serverError()}"
            serverState(ok, message)
            if (ok) "Сервер запущен · 127.0.0.1:${activity.serverPort()}" else "Ошибка запуска: ${activity.serverError()}"
        }
        lower == "server stop" -> {
            activity.stopServer()
            serverState(false, "SERVER: OFF")
            "HTTP сервер остановлен."
        }
        lower == "server token" -> {
            "Authorization: Bearer ${AgentOSWorkspaceStore.getOrCreateServerToken(context)}"
        }
        lower == "server rotate" -> {
            val token = AgentOSWorkspaceStore.rotateServerToken(context)
            "Новый токен создан. Обновите AGENTOS_TOKEN у подключённых клиентов: $token"
        }
        lower == "health" -> {
            if (!activity.serverRunning()) "Сервер не запущен."
            else {
                Thread {
                    try {
                        val connection = URL("http://127.0.0.1:${activity.serverPort()}/health").openConnection() as HttpURLConnection
                        connection.connectTimeout = 2000
                        connection.readTimeout = 2000
                        val code = connection.responseCode
                        connection.disconnect()
                        AgentOSWorkspaceStore.appendConsole(context, "SERVER", "GET /health -> HTTP $code")
                        (context as? android.app.Activity)?.runOnUiThread(refresh)
                    } catch (e: Exception) {
                        AgentOSWorkspaceStore.appendConsole(context, "WARN", "Health check: ${e.message}")
                        (context as? android.app.Activity)?.runOnUiThread(refresh)
                    }
                }.start()
                "Проверка GET /health отправлена..."
            }
        }
        lower == "export server.js" -> {
            export(nodeProxyScript(activity.serverPort()))
            "Подготовлен Node.js proxy server.js. Получите токен командой server token и задайте AGENTOS_TOKEN перед запуском."
        }
        lower == "export pipeline" -> {
            val json = JSONObject().put("schemaVersion", 1).put("nodes", JSONArray().apply {
                AgentOSWorkspaceStore.getNodes(context).forEach { node ->
                    put(
                        JSONObject()
                            .put("id", node.id)
                            .put("code", node.code)
                            .put("name", node.name)
                            .put("stage", node.stage)
                            .put("type", node.type)
                            .put("enabled", node.enabled)
                            .put("tag", node.tag)
                            .put("payload", JSONObject(node.payload))
                    )
                }
            }).toString(2)
            export(json)
            "Подготовлен JSON pipeline."
        }
        lower == "clear" -> {
            AgentOSWorkspaceStore.clearConsole(context)
            refresh()
            "Журнал очищен."
        }
        else -> "Неизвестная команда. help — список."
    }
}

private fun nodeProxyScript(port: Int): String = """
// AgentOS local development proxy; requires Node.js 18+ (Termux supported).
// The Android app must be open and its Console must have run "server start".
// Set AGENTOS_TOKEN to the value shown by the Console command "server token".
const http = require('node:http');
const UPSTREAM = process.env.AGENTOS_UPSTREAM || 'http://127.0.0.1:$port';
const TOKEN = process.env.AGENTOS_TOKEN;
const PORT = Number(process.env.PORT || 8788);
if (!TOKEN) {
  console.error('Missing AGENTOS_TOKEN. Run "server token" in the Android app Console.');
  process.exit(1);
}
const server = http.createServer((req, res) => {
  const target = new URL(req.url || '/', UPSTREAM);
  const proxy = http.request(target, {
    method: req.method,
    headers: {
      'content-type': req.headers['content-type'] || 'application/json',
      'authorization': 'Bearer ' + TOKEN
    }
  }, upstream => {
    res.writeHead(upstream.statusCode || 502, upstream.headers);
    upstream.pipe(res);
  });
  proxy.on('error', error => {
    res.writeHead(502, { 'content-type': 'application/json' });
    res.end(JSON.stringify({ ok: false, error: error.message }));
  });
  req.pipe(proxy);
});
server.listen(PORT, '127.0.0.1', () => console.log('AgentOS proxy on 127.0.0.1:' + PORT));
""".trimIndent().replace("$port", port.toString())

private fun testWebhook(context: Context, hook: AgentOSWorkspaceStore.CustomIntegration, done: () -> Unit) {
    Thread {
        val started = System.currentTimeMillis()
        var status = "ERROR"
        try {
            val connection = URL(hook.url).openConnection() as HttpURLConnection
            connection.requestMethod = "HEAD"
            connection.connectTimeout = 7000
            connection.readTimeout = 7000
            connection.instanceFollowRedirects = false
            status = "HTTP ${connection.responseCode}"
            connection.disconnect()
        } catch (e: Exception) {
            status = "ERROR · ${(e.message ?: e.javaClass.simpleName).take(80)}"
        }
        AgentOSWorkspaceStore.updateIntegrationTest(context, hook.id, status, System.currentTimeMillis() - started)
        (context as? android.app.Activity)?.runOnUiThread(done)
    }.start()
}

@Composable
private fun PageHeading(eyebrow: String, title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(eyebrow, color = AGreenBright, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Text(title, color = AText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, color = AMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun OsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = ACard),
        border = BorderStroke(1.dp, ABorder),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun StatusPill(value: String) {
    val color = when (value.lowercase()) {
        "completed", "configured", "ready", "active" -> AGreenBright
        "running", "high", "urgent" -> AAmber
        "failed", "warning", "interrupted", "locked" -> ARed
        else -> AMuted
    }
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(25.dp), border = BorderStroke(1.dp, color.copy(alpha = 0.4f))) {
        Text(value, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = color, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun EmptyState(title: String, description: String) {
    OsCard {
        Text(title, color = AText, fontWeight = FontWeight.Bold)
        Text(description, color = AMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun osFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = AField,
    unfocusedContainerColor = AField,
    focusedBorderColor = AGreenBright,
    unfocusedBorderColor = ABorder,
    focusedTextColor = AText,
    unfocusedTextColor = AText,
    cursorColor = AGreenBright
)

private fun formatTime(timestamp: Long): String =
    if (timestamp <= 0L) "—" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))