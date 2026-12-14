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
import androidx.compose.foundation.*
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aicouncil.app.AgentActivity
import com.aicouncil.app.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.UUID

private val ABackground = Color(0xFF07120B)
private val ACard = Color(0xFF101C14)
private val ARaised = Color(0xFF17271C)
private val AField = Color(0xFF0B180F)
private val AGreen = Color(0xFF45E58A)
private val AMint = Color(0xFF9BE9B7)
private val AText = Color(0xFFF0F7F1)
private val AMuted = Color(0xFF91A99A)
private val ABorder = Color(0xFF294733)
private val AAmber = Color(0xFFF5C76E)
private val ARed = Color(0xFFFF8585)

class AgentOSWorkspaceActivity : ComponentActivity() {
    private var server: AgentOSLocalServer? = null

    fun runCouncil(task: String, mode: Int, taskId: String = "", web: Boolean = true) {
        if (task.isBlank()) {
            Toast.makeText(this, "Сначала укажите задачу", Toast.LENGTH_SHORT).show()
            return
        }
        AgentOSWorkspaceStore.beginCouncilRun(this, taskId, task)
        startActivity(Intent(this, MainActivity::class.java).apply {
            putExtra("workspace_screen", 0)
            putExtra("workspace_task", task)
            putExtra("workspace_mode", mode.coerceIn(0, 4))
            putExtra("workspace_web_search", web)
            putExtra("workspace_auto_run", true)
            putExtra("workspace_return_to_compose", true)
            putExtra("agentos_managed_run", true)
            putExtra("agentos_task_id", taskId)
        })
    }

    fun runAgent(task: String, profileId: String, taskId: String = "") {
        val profile = AgentOSWorkspaceStore.getProfile(this, profileId)
        if (task.isBlank() || profile == null || !profile.enabled) {
            Toast.makeText(this, "Задача пуста или профиль выключен", Toast.LENGTH_SHORT).show()
            return
        }
        AgentOSWorkspaceStore.beginAgentRun(this, taskId, task, profile.name)
        startActivity(Intent(this, AgentActivity::class.java).apply {
            putExtra("agentos_task_prompt", task)
            putExtra("agentos_profile_id", profileId)
            putExtra("agentos_task_id", taskId)
            putExtra("agentos_auto_run", true)
            putExtra("agentos_managed_run", true)
        })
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
        window.statusBarColor = android.graphics.Color.rgb(7, 18, 11)
        window.navigationBarColor = android.graphics.Color.rgb(7, 18, 11)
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
    MaterialTheme(colorScheme = darkColorScheme(
        primary = AGreen, onPrimary = Color(0xFF052012), secondary = AMint,
        background = ABackground, surface = ACard, surfaceVariant = ARaised,
        onSurface = AText, onSurfaceVariant = AMuted, outline = ABorder, error = ARed
    ), content = content)
}

@Composable
private fun AgentOSRoot(activity: AgentOSWorkspaceActivity) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    var taskDialog by remember { mutableStateOf(false) }
    var nodeDialog by remember { mutableStateOf<AgentOSWorkspaceStore.PipelineNode?>(null) }
    var addNode by remember { mutableStateOf(false) }
    var agentDialog by remember { mutableStateOf<AgentOSWorkspaceStore.AgentProfile?>(null) }
    var messageAgent by remember { mutableStateOf<AgentOSWorkspaceStore.AgentProfile?>(null) }
    var webhookDialog by remember { mutableStateOf(false) }
    var consoleDialog by remember { mutableStateOf(false) }
    var commandDialog by remember { mutableStateOf(false) }
    var noticeDialog by remember { mutableStateOf(false) }
    var settingsDialog by remember { mutableStateOf(false) }
    var serverState by remember { mutableStateOf(activity.serverRunning()) }
    var serverLabel by remember { mutableStateOf("Сервер остановлен") }
    var exportData by remember { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) try {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(exportData) }
            Toast.makeText(context, "Файл сохранён", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, e.message ?: "Ошибка экспорта", Toast.LENGTH_LONG).show()
        }
    }

    fun refresh() { revision++ }
    fun export(name: String, value: String) { exportData = value; exportLauncher.launch(name) }

    val tasks = remember(revision) { AgentOSWorkspaceStore.getTasks(context) }
    val nodes = remember(revision) { AgentOSWorkspaceStore.getNodes(context) }
    val profiles = remember(revision) { AgentOSWorkspaceStore.getProfiles(context) }
    val hooks = remember(revision) { AgentOSWorkspaceStore.getIntegrations(context) }
    val runs = remember(revision) { AgentOSWorkspaceStore.getRuns(context) }
    val notices = remember(revision) { AgentOSWorkspaceStore.getNotifications(context) }
    val console = remember(revision) { AgentOSWorkspaceStore.getConsole(context) }
    val unread = remember(revision) { AgentOSWorkspaceStore.unreadCount(context) }

    Scaffold(containerColor = ABackground,
        topBar = {
            Row(Modifier.fillMaxWidth().background(ABackground).statusBarsPadding().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(Brush.radialGradient(listOf(AGreen, Color(0xFF17472B)), radius = 160f), CircleShape),
                    contentAlignment = Alignment.Center) { Text("✳", color = Color(0xFF052012), fontWeight = FontWeight.Black) }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("AgentOS", color = AText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                    Text("AI COUNCIL WORKSPACE", color = AMuted, style = MaterialTheme.typography.labelSmall)
                }
                HeaderAction(">_") { consoleDialog = true }
                HeaderAction("✦") { commandDialog = true }
                HeaderAction(if (unread > 0) "●" else "♧") { noticeDialog = true }
                HeaderAction("◉") { settingsDialog = true }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF09150E)) {
                listOf("Обзор" to "⌂", "Задачи" to "▤", "Pipeline" to "◇", "Агенты" to "◈", "Связи" to "⌘")
                    .forEachIndexed { i, item ->
                        NavigationBarItem(selected = tab == i, onClick = { tab = i },
                            icon = { Text(item.second, fontWeight = FontWeight.Bold) },
                            label = { Text(item.first, maxLines = 1) })
                    }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tab) {
                0 -> DashboardScreen(context, tasks, profiles, nodes, runs, hooks,
                    { taskDialog = true }, { tab = 2 }, { tab = 1 },
                    { activity.runCouncil(it.prompt, it.mode, it.id) },
                    { activity.runAgent(it.prompt, it.agentId, it.id) })
                1 -> TasksScreen(tasks, { taskDialog = true },
                    { activity.runCouncil(it.prompt, it.mode, it.id) },
                    { activity.runAgent(it.prompt, it.agentId, it.id) },
                    { item, state -> AgentOSWorkspaceStore.setTaskStatus(context, item.id, state); refresh() },
                    { item -> AgentOSWorkspaceStore.deleteTask(context, item.id); refresh() })
                2 -> PipelineScreen(nodes, context.getSharedPreferences("agentos_workspace_v1", Context.MODE_PRIVATE),
                    tasks.count { it.status == "Queued" }, { nodeDialog = it }, { addNode = true },
                    {
                        val json = JSONObject().put("schemaVersion", 1)
                            .put("nodes", JSONArray().apply {
                                nodes.forEach { n ->
                                    put(JSONObject().put("id", n.id).put("code", n.code).put("name", n.name)
                                        .put("stage", n.stage).put("type", n.type).put("status", n.status)
                                        .put("enabled", n.enabled).put("tag", n.tag).put("payload", JSONObject(n.payload)))
                                }
                            }).toString(2)
                        export("agentos-pipeline.json", json)
                    },
                    { activity.runCouncil(it, 3, "", nodes.any { n -> n.enabled && n.stage == "Api" }) })
                3 -> AgentsScreen(profiles, AgentOSWorkspaceStore.getDefaultAgent(context),
                    { agentDialog = it },
                    { profile, enabled -> AgentOSWorkspaceStore.saveProfile(context, profile.copy(enabled = enabled)); refresh() },
                    { AgentOSWorkspaceStore.setDefaultAgent(context, it); refresh() },
                    { profile -> messageAgent = profile })
                else -> IntegrationsScreen(context, hooks,
                    { activity.startActivity(Intent(activity, MainActivity::class.java).putExtra("workspace_screen", 2)) },
                    { activity.startActivity(Intent(activity, AgentActivity::class.java)) },
                    { webhookDialog = true },
                    { hook, enabled -> AgentOSWorkspaceStore.setIntegrationEnabled(context, hook.id, enabled); refresh() },
                    { hook -> AgentOSWorkspaceStore.removeIntegration(context, hook.id); refresh() },
                    { hook -> testWebhook(context, hook) { refresh() } })
            }
        }
    }

    if (taskDialog) NewTaskDialog(profiles.filter { it.enabled }, AgentOSWorkspaceStore.getDefaultAgent(context),
        { taskDialog = false }) { title, prompt, agent, priority, mode ->
        AgentOSWorkspaceStore.addTask(context, title, prompt, agent, priority, mode)
        taskDialog = false
        refresh()
    }

    if (nodeDialog != null || addNode) NodeDialog(nodeDialog, nodes.size,
        context.getSharedPreferences("agentos_workspace_v1", Context.MODE_PRIVATE).getBoolean("pipeline_locked", false),
        { nodeDialog = null; addNode = false },
        { saved ->
            val current = AgentOSWorkspaceStore.getNodes(context).toMutableList()
            val index = current.indexOfFirst { it.id == saved.id }
            if (index >= 0) current[index] = saved else current.add(saved)
            AgentOSWorkspaceStore.saveNodes(context, current)
            nodeDialog = null; addNode = false; refresh()
        },
        { id -> AgentOSWorkspaceStore.saveNodes(context, nodes.filterNot { it.id == id }); nodeDialog = null; refresh() })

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

    if (webhookDialog) WebhookDialog({ webhookDialog = false }) { name, url ->
        try {
            AgentOSWorkspaceStore.addIntegration(context, name, url)
            webhookDialog = false
            refresh()
        } catch (e: Exception) { Toast.makeText(context, e.message ?: "Некорректный URL", Toast.LENGTH_LONG).show() }
    }

    if (consoleDialog) ConsoleDialog(console, serverState, serverLabel, { consoleDialog = false }) { command ->
        val response = executeConsoleCommand(command, context, activity, ::refresh,
            { running, label -> serverState = running; serverLabel = label },
            { export("agentos-export.json", it) })
        refresh()
        response
    }

    if (commandDialog) CommandDialog({ commandDialog = false }) { prompt ->
        val response = executeAiCommand(prompt, context, activity, ::refresh)
        refresh()
        response
    }

    if (noticeDialog) NoticeDialog(notices, { noticeDialog = false }) {
        AgentOSWorkspaceStore.markNotificationsRead(context)
        refresh()
    }

    if (settingsDialog) SettingsDialog(profiles, AgentOSWorkspaceStore.getDefaultAgent(context),
        { settingsDialog = false },
        { AgentOSWorkspaceStore.setDefaultAgent(context, it); refresh() },
        {
            settingsDialog = false
            activity.startActivity(Intent(activity, MainActivity::class.java).putExtra("workspace_screen", 2))
        })
}

@Composable
private fun HeaderAction(label: String, onClick: () -> Unit) {
    Text(label, Modifier.clip(RoundedCornerShape(9.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
        color = AMint, fontWeight = FontWeight.Bold)
}

@Composable
private fun DashboardScreen(
    context: Context, tasks: List<AgentOSWorkspaceStore.TaskItem>,
    profiles: List<AgentOSWorkspaceStore.AgentProfile>, nodes: List<AgentOSWorkspaceStore.PipelineNode>,
    runs: List<AgentOSWorkspaceStore.RunRecord>, hooks: List<AgentOSWorkspaceStore.CustomIntegration>,
    onAdd: () -> Unit, onPipeline: () -> Unit, onTasks: () -> Unit,
    onCouncil: (AgentOSWorkspaceStore.TaskItem) -> Unit, onAgent: (AgentOSWorkspaceStore.TaskItem) -> Unit
) {
    val settings = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val providers = (0..3).count { i ->
        !settings.getString("url$i", "").isNullOrBlank() && !settings.getString("model$i", "").isNullOrBlank()
    }
    val queued = tasks.count { it.status == "Queued" || it.status == "Paused" }
    val running = tasks.count { it.status == "Running" }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeading("AUTONOMOUS WORKSPACE", "Командный центр", "Показатели вычисляются из локальных данных приложения.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard(Modifier.weight(1f), "Очередь", queued.toString(), "ожидают", AGreen)
            MetricCard(Modifier.weight(1f), "Активно", running.toString(), "в работе", AAmber)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard(Modifier.weight(1f), "Агенты", profiles.count { it.enabled }.toString(), "профилей включено", AMint)
            MetricCard(Modifier.weight(1f), "AI-слоты", "$providers/4", "настроено", AGreen)
        }
        OsCard {
            Text("WORKFLOW · AI COUNCIL", color = AGreen, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
            Text("Запрос → эксперты → аудит → координатор", color = AText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text("${nodes.count { it.enabled }} активных узлов · ${nodes.size} в схеме", color = AMuted, style = MaterialTheme.typography.bodySmall)
            Button(onClick = onPipeline, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) {
                Text("Открыть редактор pipeline")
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
                if (run.resultPreview.isNotBlank()) Text(run.resultPreview, color = AMuted, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        val next = tasks.firstOrNull { it.status == "Queued" || it.status == "Paused" }
        if (next != null) OsCard {
            Text("Следующая задача", color = AGreen, style = MaterialTheme.typography.labelSmall)
            Text(next.title, color = AText, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onCouncil(next) }, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) { Text("Совет ИИ") }
                OutlinedButton(onClick = { onAgent(next) }, modifier = Modifier.weight(1f)) { Text("Агент", color = AMint) }
            }
        }
        Text("${hooks.count { it.enabled }} активных webhook · ${hooks.size} сохранено", color = AMuted, style = MaterialTheme.typography.labelSmall)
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
    tasks: List<AgentOSWorkspaceStore.TaskItem>, onAdd: () -> Unit,
    onCouncil: (AgentOSWorkspaceStore.TaskItem) -> Unit, onAgent: (AgentOSWorkspaceStore.TaskItem) -> Unit,
    onStatus: (AgentOSWorkspaceStore.TaskItem, String) -> Unit, onDelete: (AgentOSWorkspaceStore.TaskItem) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf("Все") }
    val visible = when (filter) {
        "Активные" -> tasks.filter { it.status in listOf("Queued", "Running", "Paused") }
        "Завершённые" -> tasks.filter { it.status in listOf("Completed", "Failed") }
        else -> tasks
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageHeading("TASK QUEUE", "Очередь задач", "Добавление, фильтрация, повторный запуск и сохранение результата.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Все", "Активные", "Завершённые").forEach { choice ->
                    FilterChip(selected = filter == choice, onClick = { filter = choice }, label = { Text(choice) })
                }
            }
            Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) { Text("+") }
        }
        if (visible.isEmpty()) EmptyState("Очередь пуста", "Добавьте задачу для запуска через AI Council или автономного агента.")
        visible.forEach { task ->
            OsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(task.title, modifier = Modifier.weight(1f), color = AText, fontWeight = FontWeight.Bold)
                    StatusPill(task.status)
                }
                Text(task.prompt, color = AMuted, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Text("${task.priority} · режим ${task.mode} · запусков ${task.runCount}", color = AMuted, style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Button(onClick = { onCouncil(task) }, modifier = Modifier.weight(1f), enabled = task.status != "Running",
                        colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) { Text("Совет ИИ") }
                    OutlinedButton(onClick = { onAgent(task) }, modifier = Modifier.weight(1f), enabled = task.status != "Running") {
                        Text("Агент", color = AMint)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (task.status == "Completed" || task.status == "Failed") {
                        TextButton(onClick = { onStatus(task, "Queued") }) { Text("Вернуть в очередь", color = AMint) }
                    } else if (task.status != "Running") {
                        TextButton(onClick = { onStatus(task, "Completed") }) { Text("Отметить выполненной", color = AMint) }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onDelete(task) }) { Text("Удалить", color = ARed) }
                }
                if (task.result.isNotBlank()) {
                    Divider(color = ABorder)
                    Text("Последний результат", color = AGreen, style = MaterialTheme.typography.labelSmall)
                    Text(task.result, color = AText, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = TextOverflow.Ellipsis)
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
    onEdit: (AgentOSWorkspaceStore.PipelineNode) -> Unit,
    onAdd: () -> Unit,
    onExport: () -> Unit,
    onRun: (String) -> Unit
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var stage by rememberSaveable { mutableStateOf("All") }
    var task by rememberSaveable { mutableStateOf("") }
    var locked by remember { mutableStateOf(prefs.getBoolean("pipeline_locked", false)) }
    var badges by remember { mutableStateOf(prefs.getBoolean("show_stage_badges", true)) }
    var name by remember { mutableStateOf(prefs.getString("pipeline_name", "AI Council Research Pipeline") ?: "AI Council Research Pipeline") }
    var rename by remember { mutableStateOf(false) }
    val stages = listOf("All", "Trigger", "Agent", "Api", "Condition", "Output")
    val visible = nodes.filter { (stage == "All" || stage == it.stage) &&
        (query.isBlank() || it.code.contains(query, true) || it.name.contains(query, true) || it.type.contains(query, true)) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageHeading("WORKFLOW AGENT RESEARCH", "Pipeline editor", "Редактируемые узлы связаны с реальными этапами выполнения AI Council.")
        OsCard {
            Text(name, color = AText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text("${nodes.count { it.enabled }} включено из ${nodes.size} · ожидают задач: $queued", color = AMuted, style = MaterialTheme.typography.labelSmall)
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Поиск узлов") }, colors = osFieldColors())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                stages.forEach { value -> FilterChip(selected = stage == value, onClick = { stage = value }, label = { Text(if (value == "All") "Все" else value) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                OutlinedButton(onClick = { locked = !locked; prefs.edit().putBoolean("pipeline_locked", locked).apply() }, modifier = Modifier.weight(1f)) {
                    Text(if (locked) "Разблокировать" else "Lock", color = AMint)
                }
                OutlinedButton(onClick = { badges = !badges; prefs.edit().putBoolean("show_stage_badges", badges).apply() }, modifier = Modifier.weight(1f)) {
                    Text("Badges", color = AMint)
                }
                OutlinedButton(onClick = { rename = true }, modifier = Modifier.weight(1f)) { Text("Rename", color = AMint) }
            }
        }
        visible.forEachIndexed { index, node ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(30.dp).background(ARaised, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${node.order + 1}", color = AGreen, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
                OsCard(Modifier.weight(1f).clickable(enabled = !locked) { onEdit(node) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (badges) Text(node.stage.uppercase(), color = AGreen, style = MaterialTheme.typography.labelSmall)
                            Text(node.name, color = AText, fontWeight = FontWeight.Bold)
                            Text("${node.code} · ${node.type}", color = AMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            StatusPill(node.status)
                            StatusPill(if (node.enabled) node.tag else "Disabled")
                        }
                    }
                    Text(node.payload.take(120), color = AMuted, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                    if (!locked) Text("Открыть Node Inspector →", color = AMint, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (index != visible.lastIndex) Text("↓", color = AGreen, modifier = Modifier.padding(start = 40.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedButton(onClick = onAdd, enabled = !locked, modifier = Modifier.weight(1f)) { Text("+ Узел", color = AMint) }
            OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) { Text("Export JSON", color = AMint) }
        }
        OsCard {
            Text("Запустить workflow", color = AGreen, fontWeight = FontWeight.Bold)
            Text("Запуск выполняет задачу через MainActivity и CouncilExecutionEngine. API-узел использует поиск только при разрешении в настройках AI Council.",
                color = AMuted, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(task, { task = it.take(100000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
                label = { Text("Задача для pipeline") }, minLines = 3, colors = osFieldColors())
            Button(onClick = {
                if (nodes.none { it.enabled && it.stage == "Agent" } || nodes.none { it.enabled && it.stage == "Output" }) {
                    Toast.makeText(context, "Нужны включённые узлы Agent и Output", Toast.LENGTH_LONG).show()
                } else onRun(task)
            }, enabled = task.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) {
                Text("▶ Run workflow")
            }
        }
    }
    if (rename) {
        var edited by remember { mutableStateOf(name) }
        AlertDialog(onDismissRequest = { rename = false }, title = { Text("Pipeline name") },
            text = { OutlinedTextField(edited, { edited = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                name = edited.trim().ifBlank { "AI Council Research Pipeline" }
                prefs.edit().putString("pipeline_name", name).apply()
                rename = false
            }) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("Отмена") } })
    }
}

@Composable
private fun AgentsScreen(
    profiles: List<AgentOSWorkspaceStore.AgentProfile>,
    default: String,
    onEdit: (AgentOSWorkspaceStore.AgentProfile) -> Unit,
    onToggle: (AgentOSWorkspaceStore.AgentProfile, Boolean) -> Unit,
    onDefault: (String) -> Unit,
    onMessage: (AgentOSWorkspaceStore.AgentProfile) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageHeading("AUTONOMOUS AGENTS", "Профили агентов", "Один AgentLoopEngine с раздельными system prompt, модельным override и temperature.")
        profiles.forEach { profile ->
            OsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(profile.name, color = AText, fontWeight = FontWeight.Bold)
                        Text(profile.description, color = AMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = profile.enabled, onCheckedChange = { onToggle(profile, it) })
                }
                Text("Model: ${profile.modelOverride.ifBlank { "default" }} · Temperature: ${profile.temperature}",
                    color = AMuted, style = MaterialTheme.typography.labelSmall)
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
        OsCard {
            Text("Реальный механизм", color = AGreen, fontWeight = FontWeight.Bold)
            Text("Function calling, лимит шагов, отмена, журнал действий и подтверждение рискованных/MCP-инструментов работают через AgentLoopEngine.",
                color = AMuted, style = MaterialTheme.typography.bodySmall)
        }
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageHeading("INTEGRATIONS", "Подключения", "Реальные AI-слоты, настройки MCP и созданные пользователем HTTPS-webhook.")
        OsCard {
            Text("${ready.count { it }} из 4 AI-слотов настроено", color = AText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            ready.forEachIndexed { i, configured ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (configured) AGreen else AAmber, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(roles[i], color = AText, fontWeight = FontWeight.SemiBold)
                        Text(if (configured) models[i] else "URL или модель не настроены", color = AMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    StatusPill(if (configured) "Configured" else "Missing")
                }
            }
            Button(onClick = onManageModels, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) { Text("Настроить AI-провайдеры") }
        }
        OsCard {
            Text("Autonomous Agent · MCP", color = AText, fontWeight = FontWeight.Bold)
            Text("Модель: ${agentPrefs.getString("model", "").orEmpty().ifBlank { "не настроена" }}", color = AMuted, style = MaterialTheme.typography.bodySmall)
            Text(AgentOSWorkspaceStore.getMcpSummary(context), color = AMuted, style = MaterialTheme.typography.bodySmall)
            Text("Показывается последнее успешное подключение, а не фиктивный online статус.", color = AMuted, style = MaterialTheme.typography.labelSmall)
            OutlinedButton(onClick = onManageAgent, modifier = Modifier.fillMaxWidth()) { Text("Настройки агента и MCP", color = AMint) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CUSTOM WEBHOOKS", color = AGreen, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text("Пользовательские endpoints", color = AText, fontWeight = FontWeight.Bold)
            }
            Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = AGreen, contentColor = Color(0xFF052012))) { Text("+ Добавить") }
        }
        if (hooks.isEmpty()) EmptyState("Webhook не добавлены", "Добавьте HTTPS endpoint. Проверка отправит HEAD, вызов из агента требует подтверждения.")
        hooks.forEach { hook ->
            OsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(hook.name, color = AText, fontWeight = FontWeight.Bold)
                        Text(hook.url, color = AMuted, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(checked = hook.enabled, onCheckedChange = { onToggle(hook, it) })
                }
                Text("Последняя проверка: ${hook.lastStatus}" + if (hook.lastLatencyMs >= 0) " · ${hook.lastLatencyMs} ms" else "",
                    color = AMuted, style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onTest(hook) }, modifier = Modifier.weight(1f)) { Text("Test webhook", color = AMint) }
                    TextButton(onClick = { onDelete(hook) }) { Text("Удалить", color = ARed) }
                }
            }
        }
    }
}

@Composable
private fun NewTaskDialog(
    profiles: List<AgentOSWorkspaceStore.AgentProfile>,
    default: String,
    onDismiss: () -> Unit,
    onCreate: (String, String, String, String, Int) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var agent by remember { mutableStateOf(default) }
    var priority by remember { mutableStateOf("Normal") }
    var mode by remember { mutableIntStateOf(3) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Новая задача") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(title, { title = it.take(120) }, modifier = Modifier.fillMaxWidth(), label = { Text("Название") })
            OutlinedTextField(prompt, { prompt = it.take(100000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                label = { Text("Описание") }, minLines = 4)
            Text("Профиль агента", color = AMuted, style = MaterialTheme.typography.labelSmall)
            profiles.forEach { profile -> Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = agent == profile.id, onClick = { agent = profile.id })
                Text(profile.name, color = AText)
            } }
            Text("Приоритет", color = AMuted, style = MaterialTheme.typography.labelSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Low", "Normal", "High", "Urgent").forEach { value ->
                    FilterChip(selected = priority == value, onClick = { priority = value }, label = { Text(value) })
                }
            }
            Text("Режим AI Council", color = AMuted, style = MaterialTheme.typography.labelSmall)
            listOf("Быстрый" to 0, "Совет" to 1, "Проверка" to 2, "Разбор" to 3, "Авто" to 4).forEach { (label, value) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == value, onClick = { mode = value })
                    Text(label, color = AText)
                }
            }
        } },
        confirmButton = { TextButton(enabled = prompt.isNotBlank(), onClick = { onCreate(title, prompt, agent, priority, mode) }) { Text("Добавить в очередь") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}

@Composable
private fun NodeDialog(
    node: AgentOSWorkspaceStore.PipelineNode?,
    nextOrder: Int,
    locked: Boolean,
    onDismiss: () -> Unit,
    onSave: (AgentOSWorkspaceStore.PipelineNode) -> Unit,
    onDelete: (String) -> Unit
) {
    val base = node ?: AgentOSWorkspaceStore.PipelineNode(
        "node-${UUID.randomUUID().toString().take(8)}", "USR-${(nextOrder + 1).toString().padStart(3, '0')}",
        "", "Custom action", "Agent", "Waiting", "Active", true, "{}", nextOrder)
    var name by remember(base.id) { mutableStateOf(base.name) }
    var code by remember(base.id) { mutableStateOf(base.code) }
    var type by remember(base.id) { mutableStateOf(base.type) }
    var stage by remember(base.id) { mutableStateOf(base.stage) }
    var tag by remember(base.id) { mutableStateOf(base.tag) }
    var enabled by remember(base.id) { mutableStateOf(base.enabled) }
    var payload by remember(base.id) { mutableStateOf(base.payload) }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (node == null) "Добавить узел" else "Node Inspector") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(name, { name = it.take(100) }, modifier = Modifier.fillMaxWidth(), label = { Text("Name") })
            OutlinedTextField(code, { code = it.take(40) }, modifier = Modifier.fillMaxWidth(), label = { Text("Code") })
            OutlinedTextField(type, { type = it.take(100) }, modifier = Modifier.fillMaxWidth(), label = { Text("Type") })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Trigger", "Agent", "Api", "Condition", "Output").forEach { value ->
                    FilterChip(selected = stage == value, onClick = { stage = value }, label = { Text(value) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Enabled", modifier = Modifier.weight(1f), color = AText)
                Switch(checked = enabled, enabled = !locked, onCheckedChange = { enabled = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = tag == "Active", onClick = { tag = "Active" }, label = { Text("Active") })
                FilterChip(selected = tag == "Standby", onClick = { tag = "Standby" }, label = { Text("Standby") })
            }
            OutlinedTextField(payload, { payload = it.take(12000); error = "" },
                modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp), label = { Text("Payload JSON") }, minLines = 4)
            if (error.isNotBlank()) Text(error, color = ARed)
        } },
        confirmButton = { TextButton(enabled = !locked && name.isNotBlank() && code.isNotBlank(), onClick = {
            try {
                JSONObject(payload)
                onSave(base.copy(name = name.trim(), code = code.trim(), type = type.trim(),
                    stage = stage, tag = tag, enabled = enabled, payload = payload))
            } catch (_: Exception) { error = "Payload должен быть JSON-объектом." }
        }) { Text("Сохранить") } },
        dismissButton = { Row {
            if (node != null && !locked) TextButton(onClick = { onDelete(node.id) }) { Text("Удалить", color = ARed) }
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        } })
}

@Composable
private fun AgentDialog(profile: AgentOSWorkspaceStore.AgentProfile, onDismiss: () -> Unit, onSave: (AgentOSWorkspaceStore.AgentProfile) -> Unit) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var description by remember(profile.id) { mutableStateOf(profile.description) }
    var prompt by remember(profile.id) { mutableStateOf(profile.systemPrompt) }
    var model by remember(profile.id) { mutableStateOf(profile.modelOverride) }
    var temperature by remember(profile.id) { mutableFloatStateOf(profile.temperature) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Agent configuration") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(name, { name = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("Name") })
            OutlinedTextField(description, { description = it.take(240) }, modifier = Modifier.fillMaxWidth(), label = { Text("Description") })
            OutlinedTextField(model, { model = it.take(160) }, modifier = Modifier.fillMaxWidth(), label = { Text("Model override") })
            Text("Temperature: $temperature", color = AMuted)
            Slider(value = temperature, onValueChange = { temperature = it }, valueRange = 0f..2f)
            OutlinedTextField(prompt, { prompt = it.take(8000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                label = { Text("System prompt") }, minLines = 5)
        } },
        confirmButton = { TextButton(onClick = {
            onSave(profile.copy(name = name.trim().ifBlank { profile.name }, description = description,
                systemPrompt = prompt, modelOverride = model.trim(), temperature = temperature))
        }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}

@Composable
private fun AgentMessageDialog(
    profile: AgentOSWorkspaceStore.AgentProfile,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit
) {
    var prompt by remember(profile.id) { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Message ${profile.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(profile.description, color = AMuted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(prompt, { prompt = it.take(100000) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    label = { Text("Задача для агента") }, minLines = 4)
            }
        },
        confirmButton = { TextButton(enabled = prompt.isNotBlank(), onClick = { onSend(prompt.trim()) }) { Text("Запустить агента") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun WebhookDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Новый HTTPS webhook") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("Name") })
            OutlinedTextField(url, { url = it.take(1000) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("HTTPS URL") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Text("Проверка отправит HEAD. Передача данных через POST должна требовать подтверждения.", color = AMuted, style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { TextButton(enabled = name.isNotBlank() && url.startsWith("https://"), onClick = { onSave(name, url) }) { Text("Добавить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}

@Composable
private fun ConsoleDialog(
    logs: List<AgentOSWorkspaceStore.ConsoleEntry>,
    serverRunning: Boolean,
    serverLabel: String,
    onDismiss: () -> Unit,
    onCommand: (String) -> String
) {
    var input by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = {
        Column {
            Text("AgentOS Console >_", color = AText)
            Text(serverLabel, color = if (serverRunning) AGreen else AMuted, style = MaterialTheme.typography.labelSmall)
        }
    }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            logs.takeLast(35).forEach {
                Text("[${formatTime(it.at)}] [${it.level}] ${it.message}", color = if (it.level == "WARN") AAmber else AMint, style = MaterialTheme.typography.labelSmall)
            }
            if (result.isNotBlank()) Text(result, color = AText, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(input, { input = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Command") }, singleLine = true)
        }
    }, confirmButton = { TextButton(onClick = { result = onCommand(input); input = "" }) { Text("Выполнить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } })
}

@Composable
private fun CommandDialog(onDismiss: () -> Unit, onSubmit: (String) -> String) {
    var input by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("AI Command Center") },
        text = { Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Команды очереди выполняются локально; обычный запрос передаётся AgentLoopEngine.", color = AMuted, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(input, { input = it.take(10000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
                label = { Text("Команда или задача") }, minLines = 4)
            if (result.isNotBlank()) OsCard { Text(result, color = AText, style = MaterialTheme.typography.bodySmall) }
            Text("add task: … · run pipeline: … · status · connect mcp", color = AMuted, style = MaterialTheme.typography.labelSmall)
        } },
        confirmButton = { TextButton(enabled = input.isNotBlank(), onClick = { result = onSubmit(input); input = "" }) { Text("Отправить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } })
}

@Composable
private fun NoticeDialog(notices: List<AgentOSWorkspaceStore.Notice>, onDismiss: () -> Unit, onReadAll: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Уведомления") },
        text = { Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (notices.isEmpty()) Text("Пока нет уведомлений", color = AMuted)
            notices.take(25).forEach { notice ->
                OsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(notice.title, modifier = Modifier.weight(1f), color = AText, fontWeight = FontWeight.Bold)
                        if (notice.unread) Box(Modifier.size(7.dp).background(AGreen, CircleShape))
                    }
                    Text(notice.message, color = AMuted, style = MaterialTheme.typography.bodySmall)
                    Text(formatTime(notice.at), color = AMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        } },
        confirmButton = { TextButton(onClick = onReadAll) { Text("Прочитать все") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } })
}

@Composable
private fun SettingsDialog(
    profiles: List<AgentOSWorkspaceStore.AgentProfile>,
    defaultAgent: String,
    onDismiss: () -> Unit,
    onDefault: (String) -> Unit,
    onOpenApi: () -> Unit
) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Workspace settings") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Профиль агента по умолчанию", color = AMuted)
            profiles.forEach { profile -> Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = defaultAgent == profile.id, onClick = { onDefault(profile.id) }, enabled = profile.enabled)
                Text(profile.name, color = AText)
            } }
            Divider(color = ABorder)
            Text("API-ключи остаются в настройках AI Council и Android Keystore.", color = AMuted, style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { TextButton(onClick = onOpenApi) { Text("Настройки API") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } })
}

private fun executeAiCommand(raw: String, context: Context, activity: AgentOSWorkspaceActivity, refresh: () -> Unit): String {
    val text = raw.trim()
    val lower = text.lowercase()
    AgentOSWorkspaceStore.appendConsole(context, "COMMAND", text)
    return when {
        lower.startsWith("add task:") || lower.startsWith("создай задачу:") -> {
            val prompt = text.substringAfter(':').trim()
            if (prompt.isBlank()) "После двоеточия укажите текст."
            else {
                val id = AgentOSWorkspaceStore.addTask(context, prompt.take(90), prompt,
                    AgentOSWorkspaceStore.getDefaultAgent(context), "Normal", 3)
                refresh()
                "Добавлено в очередь: $id. Запуск не начат."
            }
        }
        lower.startsWith("run pipeline:") || lower.startsWith("запусти pipeline:") -> {
            val prompt = text.substringAfter(':').trim()
            if (prompt.isBlank()) "Укажите задачу после двоеточия."
            else { activity.runCouncil(prompt, 3, "", true); "Workflow запущен через AI Council." }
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
            activity.startActivity(Intent(activity, AgentActivity::class.java))
            "Открыты настройки MCP клиента."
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
server init | server start | server stop | health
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
            else { activity.runCouncil(prompt, 3, "", true); "Pipeline запущен через движок AI Council." }
        }
        lower == "server init" -> {
            AgentOSWorkspaceStore.setServerInitialized(context, true)
            "Маршруты: /health, /v1/status, /v1/tasks, /v1/agents, POST /v1/tasks, POST /v1/pipeline/run, POST /v1/agents/ask, DELETE /v1/tasks/:id. Выполните server start."
        }
        lower == "server start" -> {
            AgentOSWorkspaceStore.setServerInitialized(context, true)
            val ok = activity.startServer()
            val message = if (ok) "Сервер запущен · 127.0.0.1:${activity.serverPort()}" else "Ошибка запуска: ${activity.serverError()}"
            serverState(ok, message)
            message
        }
        lower == "server stop" -> {
            activity.stopServer()
            serverState(false, "Сервер остановлен")
            "HTTP сервер остановлен."
        }
        lower == "health" -> {
            if (!activity.serverRunning()) "Сервер не запущен."
            else try {
                val connection = URL("http://127.0.0.1:${activity.serverPort()}/health").openConnection() as HttpURLConnection
                connection.connectTimeout = 2000
                connection.readTimeout = 2000
                val code = connection.responseCode
                connection.disconnect()
                "GET /health → HTTP $code"
            } catch (e: Exception) { "Health check: ${e.message}" }
        }
        lower == "export server.js" -> {
            export(nodeProxyScript(activity.serverPort()))
            "Подготовлен Node.js proxy server.js."
        }
        lower == "export pipeline" -> {
            val json = JSONObject().put("schemaVersion", 1).put("nodes", JSONArray().apply {
                AgentOSWorkspaceStore.getNodes(context).forEach { node ->
                    put(JSONObject().put("id", node.id).put("code", node.code).put("name", node.name)
                        .put("stage", node.stage).put("type", node.type).put("enabled", node.enabled)
                        .put("tag", node.tag).put("payload", JSONObject(node.payload)))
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
// The Android app must be open and its Console must have run server start.
const http = require('node:http');
const UPSTREAM = process.env.AGENTOS_UPSTREAM || 'http://127.0.0.1:$port';
const PORT = Number(process.env.PORT || 8788);
const server = http.createServer((req, res) => {
  const target = new URL(req.url || '/', UPSTREAM);
  const proxy = http.request(target, { method: req.method, headers: { 'content-type': req.headers['content-type'] || 'application/json' } }, upstream => {
    res.writeHead(upstream.statusCode || 502, upstream.headers);
    upstream.pipe(res);
  });
  proxy.on('error', error => { res.writeHead(502, { 'content-type': 'application/json' }); res.end(JSON.stringify({ ok: false, error: error.message })); });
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
        Text(eyebrow, color = AGreen, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Text(title, color = AText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, color = AMuted, style = MaterialTheme.typography.bodySmall)
    }
}
@Composable
private fun OsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = ACard),
        border = BorderStroke(1.dp, ABorder), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}
@Composable
private fun StatusPill(value: String) {
    val color = when (value.lowercase()) {
        "completed", "configured", "ready", "active" -> AGreen
        "running", "high", "urgent" -> AAmber
        "failed", "warning", "interrupted" -> ARed
        else -> AMuted
    }
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(25.dp), border = BorderStroke(1.dp, color.copy(alpha = 0.4f))) {
        Text(value, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = color, style = MaterialTheme.typography.labelSmall)
    }
}
@Composable
private fun EmptyState(title: String, description: String) {
    OsCard { Text(title, color = AText, fontWeight = FontWeight.Bold); Text(description, color = AMuted, style = MaterialTheme.typography.bodySmall) }
}
@Composable
private fun osFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = AField, unfocusedContainerColor = AField, focusedBorderColor = AGreen,
    unfocusedBorderColor = ABorder, focusedTextColor = AText, unfocusedTextColor = AText, cursorColor = AGreen
)
private fun formatTime(timestamp: Long): String =
    if (timestamp <= 0L) "—" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))
