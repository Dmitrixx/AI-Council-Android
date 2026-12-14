package com.aicouncil.app.ui.dashboard

import android.content.SharedPreferences
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.content.Intent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.aicouncil.app.AgentActivity
import com.aicouncil.app.CouncilResultModel
import com.aicouncil.app.MainActivity
import com.aicouncil.app.UiThemePolicy
import java.text.DateFormat
import java.util.Date

private data class WorkspacePalette(
    val background: Color,
    val card: Color,
    val cardRaised: Color,
    val field: Color,
    val accent: Color,
    val accentInk: Color,
    val secondary: Color,
    val text: Color,
    val muted: Color,
    val stroke: Color,
    val statusBackground: Color,
    val statusStroke: Color,
    val disabled: Color,
    val disabledInk: Color,
    val roleBlue: Color,
    val roleAmber: Color
)

private val DarkPalette = WorkspacePalette(
    background = Color(0xFF06110B),
    card = Color(0xFF0D1B13),
    cardRaised = Color(0xFF12271A),
    field = Color(0xFF09170F),
    accent = Color(0xFF45E58A),
    accentInk = Color(0xFF052012),
    secondary = Color(0xFF9BE9B7),
    text = Color(0xFFF0F7F1),
    muted = Color(0xFF91A99A),
    stroke = Color(0xFF244631),
    statusBackground = Color(0xFF113820),
    statusStroke = Color(0xFF2B7B48),
    disabled = Color(0xFF203A2A),
    disabledInk = Color(0xFF7D9A83),
    roleBlue = Color(0xFF78B9F7),
    roleAmber = Color(0xFFF5C76E)
)

private val LightPalette = WorkspacePalette(
    background = Color(0xFFF5F7FA),
    card = Color(0xFFFFFFFF),
    cardRaised = Color(0xFFEFF3F8),
    field = Color(0xFFF1F4F8),
    accent = Color(0xFF08786C),
    accentInk = Color(0xFFFFFFFF),
    secondary = Color(0xFF6546B8),
    text = Color(0xFF172033),
    muted = Color(0xFF5F6C80),
    stroke = Color(0xFFD6DFEB),
    statusBackground = Color(0xFFE5F5F1),
    statusStroke = Color(0xFFB7DCD5),
    disabled = Color(0xFFE1E7EF),
    disabledInk = Color(0xFF68778B),
    roleBlue = Color(0xFF275BAB),
    roleAmber = Color(0xFF8D5200)
)

private val LocalWorkspacePalette = staticCompositionLocalOf { DarkPalette }
private val Modes = listOf("Быстрый", "Совет", "Проверка", "Разбор", "Авто")
private val ModeHints = listOf(
    "Один ИИ отвечает быстро.",
    "Три независимых эксперта и отдельный координатор.",
    "Два ИИ проверяют ответ и ищут ошибки.",
    "Три эксперта, взаимная критика и итог координатора.",
    "Стратегия выбирается по содержанию задачи и локальной адаптации."
)

/**
 * Main task-first workspace. User preferences are read from the same settings
 * store as MainActivity; only non-secret draft text is mirrored there.
 */
class ComposeDashboardActivity : ComponentActivity() {
    private val settings: SharedPreferences by lazy {
        getSharedPreferences("settings", MODE_PRIVATE)
    }

    private var workspaceTask by mutableStateOf("")
    private var selectedMode by mutableIntStateOf(1)
    private var webSearch by mutableStateOf(false)
    private var localOnlyMode by mutableStateOf(false)
    private var useLightTheme by mutableStateOf(false)
    private var configuredProviders by mutableIntStateOf(0)
    private var providerModels by mutableStateOf(List(4) { "" })
    private var providerReady by mutableStateOf(List(4) { false })
    private var latestResult by mutableStateOf("")
    private var latestResultTask by mutableStateOf("")
    private var latestResultMode by mutableIntStateOf(1)
    private var latestResultAt by mutableLongStateOf(0L)
    private var latestResultFailed by mutableStateOf(false)
    private var latestResultInterrupted by mutableStateOf(false)
    private var latestResultTruncated by mutableStateOf(false)
    private var latestResultDurations by mutableStateOf(longArrayOf())

    private val saveHandler = Handler(Looper.getMainLooper())
    private val pendingSave = Runnable { persistWorkspaceState() }
    private var stateLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshWorkspaceState()
        stateLoaded = true
        setContent {
            val palette = if (useLightTheme) LightPalette else DarkPalette
            CompositionLocalProvider(LocalWorkspacePalette provides palette) {
                MaterialTheme(
                    colorScheme = if (useLightTheme) {
                        lightColorScheme(
                            primary = palette.accent,
                            onPrimary = palette.accentInk,
                            secondary = palette.secondary,
                            background = palette.background,
                            surface = palette.card,
                            surfaceVariant = palette.cardRaised,
                            onSurface = palette.text,
                            onSurfaceVariant = palette.muted,
                            outline = palette.stroke
                        )
                    } else {
                        darkColorScheme(
                            primary = palette.accent,
                            onPrimary = palette.accentInk,
                            secondary = palette.secondary,
                            background = palette.background,
                            surface = palette.card,
                            surfaceVariant = palette.cardRaised,
                            onSurface = palette.text,
                            onSurfaceVariant = palette.muted,
                            outline = palette.stroke
                        )
                    }
                ) {
                    WorkspaceScreen(
                        task = workspaceTask,
                        mode = selectedMode,
                        webSearch = webSearch,
                        localOnlyMode = localOnlyMode,
                        configuredProviders = configuredProviders,
                        providerModels = providerModels,
                        providerReady = providerReady,
                        latestResult = latestResult,
                        latestResultTask = latestResultTask,
                        latestResultMode = latestResultMode,
                        latestResultAt = latestResultAt,
                        latestResultFailed = latestResultFailed,
                        latestResultInterrupted = latestResultInterrupted,
                        latestResultTruncated = latestResultTruncated,
                        latestResultDurations = latestResultDurations,
                        onTaskChange = { value ->
                            workspaceTask = value.take(100000)
                            schedulePersist()
                        },
                        onModeChange = { value ->
                            selectedMode = value.coerceIn(0, Modes.lastIndex)
                            schedulePersist()
                        },
                        onWebSearchChange = { value ->
                            if (!localOnlyMode) {
                                webSearch = value
                                schedulePersist()
                            }
                        },
                        onRun = { task, mode, web ->
                            persistWorkspaceState()
                            startActivity(Intent(this, MainActivity::class.java).apply {
                                putExtra("workspace_screen", 0)
                                putExtra("workspace_task", task)
                                putExtra("workspace_mode", mode)
                                putExtra("workspace_web_search", web)
                                putExtra("workspace_auto_run", true)
                                putExtra("workspace_return_to_compose", true)
                            })
                        },
                        onOpenLatestResult = {
                            openLatestResultDetails(focusFollowUp = false)
                        },
                        onContinueDialogue = {
                            openLatestResultDetails(focusFollowUp = true)
                        },
                        onCopyLatestResult = { result ->
                            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("AI Council", result))
                            Toast.makeText(this, "Полный результат скопирован", Toast.LENGTH_SHORT).show()
                        },
                        onImport = {
                            persistWorkspaceState()
                            startActivity(Intent(this, MainActivity::class.java).apply {
                                putExtra("workspace_screen", 0)
                                putExtra("workspace_open_import", true)
                            })
                        },
                        onSection = { section ->
                            persistWorkspaceState()
                            startActivity(Intent(this, MainActivity::class.java).apply {
                                putExtra("workspace_screen", section.coerceIn(0, 2))
                            })
                        },
                        onAgent = {
                            persistWorkspaceState()
                            startActivity(Intent(this, AgentActivity::class.java))
                        }
                    )
                }
            }
        }
        updateSystemBars()
    }

    private fun openLatestResultDetails(focusFollowUp: Boolean) {
        persistWorkspaceState()
        startActivity(Intent(this, MainActivity::class.java).apply {
            putExtra("workspace_screen", 0)
            putExtra("workspace_open_latest_result", true)
            putExtra("workspace_focus_followup", focusFollowUp)
        })
    }

    override fun onResume() {
        super.onResume()
        if (stateLoaded) {
            refreshWorkspaceState()
            updateSystemBars()
        }
    }

    override fun onPause() {
        saveHandler.removeCallbacks(pendingSave)
        persistWorkspaceState()
        super.onPause()
    }

    override fun onDestroy() {
        saveHandler.removeCallbacks(pendingSave)
        persistWorkspaceState()
        super.onDestroy()
    }

    private fun schedulePersist() {
        saveHandler.removeCallbacks(pendingSave)
        saveHandler.postDelayed(pendingSave, 300L)
    }

    private fun persistWorkspaceState() {
        if (!stateLoaded) return
        // These values are ordinary local drafts/preferences, never API credentials.
        settings.edit()
            .putString("draftPrompt", workspaceTask.take(100000))
            .putString("draftMode", selectedMode.toString())
            .putInt("mode", selectedMode.coerceIn(0, Modes.lastIndex))
            .putBoolean("webSearchEnabled", webSearch && !localOnlyMode)
            .apply()
    }

    private fun refreshWorkspaceState() {
        workspaceTask = (settings.getString("draftPrompt", "") ?: "").take(100000)

        val draftMode = try {
            settings.getInt("draftMode", -1).takeIf { it >= 0 }
        } catch (wrongStoredType: ClassCastException) {
            settings.getString("draftMode", null)?.toIntOrNull()
        }
        val savedMode = if (settings.contains("mode")) {
            settings.getInt("mode", 1)
        } else {
            draftMode ?: 1
        }
        selectedMode = savedMode.coerceIn(0, Modes.lastIndex)

        localOnlyMode = settings.getBoolean("localOnlyMode", false)
        webSearch = !localOnlyMode && settings.getBoolean("webSearchEnabled", false)

        providerModels = (0..3).map { index ->
            settings.getString("model$index", "")?.trim().orEmpty()
        }
        providerReady = (0..3).map { index ->
            !settings.getString("url$index", "").isNullOrBlank() &&
                !settings.getString("model$index", "").isNullOrBlank()
        }
        configuredProviders = providerReady.count { it }

        latestResult = (settings.getString("workspaceLatestResult", "") ?: "").take(60000)
        latestResultTask = (settings.getString("workspaceLatestTask", "") ?: "").take(30000)
        latestResultMode = settings.getInt("workspaceLatestMode", 1).coerceIn(0, Modes.lastIndex)
        latestResultAt = settings.getLong("workspaceLatestTime", 0L)
        latestResultFailed = settings.getBoolean("workspaceLatestFailed", false)
        latestResultInterrupted = settings.getBoolean("workspaceLatestInterrupted", false)
        latestResultTruncated = settings.getBoolean("workspaceLatestTruncated", false)
        latestResultDurations = try {
            val values = org.json.JSONArray(settings.getString("workspaceLatestDurations", "[]") ?: "[]")
            LongArray(values.length()) { index -> values.optLong(index, -1L) }
        } catch (invalidDurations: Exception) {
            longArrayOf()
        }

        val selectedTheme = UiThemePolicy.normalizeMode(
            settings.getString("appTheme", UiThemePolicy.SYSTEM)
        )
        val systemNight =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        useLightTheme = UiThemePolicy.useLightTheme(selectedTheme, systemNight)
    }

    private fun updateSystemBars() {
        val color = if (useLightTheme) LightPalette.background else DarkPalette.background
        window.statusBarColor = color.toArgb()
        window.navigationBarColor = color.toArgb()
        var flags = if (useLightTheme) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        if (useLightTheme && android.os.Build.VERSION.SDK_INT >= 26) {
            flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.decorView.systemUiVisibility = flags
    }
}

@Composable
private fun WorkspaceScreen(
    task: String,
    mode: Int,
    webSearch: Boolean,
    localOnlyMode: Boolean,
    configuredProviders: Int,
    providerModels: List<String>,
    providerReady: List<Boolean>,
    latestResult: String,
    latestResultTask: String,
    latestResultMode: Int,
    latestResultAt: Long,
    latestResultFailed: Boolean,
    latestResultInterrupted: Boolean,
    latestResultTruncated: Boolean,
    latestResultDurations: LongArray,
    onTaskChange: (String) -> Unit,
    onModeChange: (Int) -> Unit,
    onWebSearchChange: (Boolean) -> Unit,
    onRun: (String, Int, Boolean) -> Unit,
    onOpenLatestResult: () -> Unit,
    onCopyLatestResult: (String) -> Unit,
    onContinueDialogue: () -> Unit,
    onImport: () -> Unit,
    onSection: (Int) -> Unit,
    onAgent: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        containerColor = palette.background,
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF09150E),
                contentColor = palette.text
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Text("⌂") },
                    label = { Text("Обзор") },
                    modifier = Modifier.testTag("workspace.tab.dashboard")
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Text("＋") },
                    label = { Text("Задача") },
                    modifier = Modifier.testTag("workspace.tab.task")
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Text("✧") },
                    label = { Text("Совет") },
                    modifier = Modifier.testTag("workspace.tab.council")
                )
                NavigationBarItem(
                    selected = false,
                    onClick = onAgent,
                    icon = { Text("◈") },
                    label = { Text("Агент") },
                    modifier = Modifier.testTag("workspace.tab.agent")
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Text("⌘") },
                    label = { Text("Интеграции") },
                    modifier = Modifier.testTag("workspace.tab.integrations")
                )
            }
        }
    ) { bars ->
        Column(
            Modifier.fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .padding(top = bars.calculateTopPadding())
                .padding(bottom = bars.calculateBottomPadding())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (selectedTab) {
                0 -> DashboardHome(
                    configuredProviders = configuredProviders,
                    providerModels = providerModels,
                    providerReady = providerReady,
                    latestResult = latestResult,
                    latestResultTask = latestResultTask,
                    onTask = { selectedTab = 1 },
                    onCouncil = { selectedTab = 2 },
                    onAgent = onAgent,
                    onIntegrations = { selectedTab = 4 },
                    onHistory = { onSection(1) },
                    onOpenLatestResult = onOpenLatestResult
                )
                1 -> {
                Header(configuredProviders)
    
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Рабочее пространство",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.text,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Новая задача · независимый анализ · сводный вывод",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.muted
                    )
                }
    
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.stroke),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Column(
                        Modifier.padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "ВАША ЗАДАЧА",
                                color = palette.accent,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${task.length} / 100 000",
                                color = palette.muted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        OutlinedTextField(
                            value = task,
                            onValueChange = onTaskChange,
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 145.dp)
                                .testTag("workspace.taskInput"),
                            placeholder = {
                                Text("Опишите задачу, вопрос или ситуацию…", color = palette.muted)
                            },
                            minLines = 5,
                            maxLines = 9,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = palette.field,
                                unfocusedContainerColor = palette.field,
                                focusedBorderColor = palette.accent,
                                unfocusedBorderColor = palette.stroke,
                                focusedTextColor = palette.text,
                                unfocusedTextColor = palette.text,
                                cursorColor = palette.accent
                            )
                        )
    
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onImport,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = RoundedCornerShape(13.dp),
                                border = BorderStroke(1.dp, palette.stroke),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text("＋ Материалы", color = palette.text, maxLines = 1)
                            }
                            Surface(
                                modifier = Modifier.weight(1f),
                                color = palette.cardRaised,
                                shape = RoundedCornerShape(13.dp),
                                border = BorderStroke(1.dp, palette.stroke)
                            ) {
                                Row(
                                    Modifier.padding(
                                        start = 10.dp,
                                        end = 6.dp,
                                        top = 4.dp,
                                        bottom = 4.dp
                                    ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Веб-поиск",
                                            color = palette.text,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            if (localOnlyMode) "Заблокирован локальным режимом"
                                            else "Внешние источники",
                                            color = palette.muted,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    Switch(
                                        checked = webSearch,
                                        enabled = !localOnlyMode,
                                        onCheckedChange = onWebSearchChange,
                                        modifier = Modifier.testTag("workspace.webSearch")
                                    )
                                }
                            }
                        }
                        Text(
                            if (localOnlyMode) {
                                "Включён строгий локальный режим. Поисковые запросы не отправляются внешним сервисам."
                            } else {
                                "Импорт PDF, DOCX, XLSX и фото использует существующий модуль OCR. Поисковая фраза отправляется внешним сервисам только при включённом переключателе."
                            },
                            color = palette.muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
    
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.stroke),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Column(
                        Modifier.padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "РЕЖИМ АНАЛИЗА",
                                color = palette.accent,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.weight(1f))
                            Text("5 вариантов", color = palette.muted, style = MaterialTheme.typography.labelSmall)
                        }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Modes.forEachIndexed { index, label ->
                                FilterChip(
                                    selected = mode == index,
                                    onClick = { onModeChange(index) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                        .testTag("workspace.mode.$index"),
                                    label = {
                                        Text(
                                            label,
                                            fontWeight = if (mode == index) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                )
                            }
                        }
                        Text(ModeHints[mode.coerceIn(0, ModeHints.lastIndex)], color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
    
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Состав команды",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.text,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.weight(1f))
                        Text("4 роли", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        RoleCard(Modifier.weight(1f), "01", "Основной эксперт", "Решает задачу", palette.accent)
                        RoleCard(Modifier.weight(1f), "02", "Независимый", "Проверяет отдельно", palette.secondary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        RoleCard(Modifier.weight(1f), "03", "Аудитор", "Ищет ошибки и пробелы", palette.roleBlue)
                        RoleCard(Modifier.weight(1f), "04", "Координатор", "Сводит ответы", palette.roleAmber)
                    }
                }
    
                Button(
                    onClick = { onRun(task.trim(), mode, webSearch && !localOnlyMode) },
                    enabled = task.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .testTag("workspace.run"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.accentInk,
                        disabledContainerColor = palette.disabled,
                        disabledContentColor = palette.disabledInk
                    )
                ) {
                    Text(
                        "Запустить совет  →",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
    
                Text(
                    "Провайдеры и API-ключи настраиваются во вкладке «Подключения».",
                    color = palette.muted,
                    style = MaterialTheme.typography.bodySmall
                )
    
                if (latestResult.isNotBlank()) {
                    LatestResultCard(
                        task = latestResultTask,
                        result = latestResult,
                        mode = latestResultMode,
                        completedAt = latestResultAt,
                        failed = latestResultFailed,
                        interrupted = latestResultInterrupted,
                        truncated = latestResultTruncated,
                        durations = latestResultDurations,
                        onCopy = { onCopyLatestResult(latestResult) },
                        onOpenDetails = onOpenLatestResult,
                        onContinueDialogue = onContinueDialogue
                    )
                }
    
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.cardRaised),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                "Продолжить работу",
                                color = palette.text,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "История задач и сохранённые проекты.",
                                color = palette.muted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = { onSection(1) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.stroke,
                                contentColor = palette.text
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("История")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                }
                2 -> CouncilBoardScreen(
                    latestResult = latestResult,
                    latestResultTask = latestResultTask,
                    latestResultMode = latestResultMode,
                    latestResultAt = latestResultAt,
                    latestResultFailed = latestResultFailed,
                    latestResultInterrupted = latestResultInterrupted,
                    latestResultTruncated = latestResultTruncated,
                    latestResultDurations = latestResultDurations,
                    onStart = { selectedTab = 1 },
                    onOpenDetails = onOpenLatestResult,
                    onContinue = onContinueDialogue,
                    onCopy = { onCopyLatestResult(latestResult) }
                )
                4 -> IntegrationsHub(
                    configuredProviders = configuredProviders,
                    providerModels = providerModels,
                    providerReady = providerReady,
                    onManage = { onSection(2) },
                    onAgent = onAgent
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}



@Composable
private fun DashboardHome(
    configuredProviders: Int,
    providerModels: List<String>,
    providerReady: List<Boolean>,
    latestResult: String,
    latestResultTask: String,
    onTask: () -> Unit,
    onCouncil: () -> Unit,
    onAgent: () -> Unit,
    onIntegrations: () -> Unit,
    onHistory: () -> Unit,
    onOpenLatestResult: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    var query by rememberSaveable { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(38.dp)
                        .background(
                            Brush.radialGradient(listOf(Color(0xFF3EEB85), Color(0xFF103A21))),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✳", color = Color(0xFF05200F), fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("AI COUNCIL", color = palette.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("MULTI-AGENT COMMAND CENTER", color = palette.muted, style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.weight(1f))
            Surface(
                color = palette.statusBackground,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, palette.statusStroke)
            ) {
                Text(
                    "●  СИСТЕМА ГОТОВА",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    color = palette.accent,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(80) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("workspace.quickSearch"),
            singleLine = true,
            placeholder = { Text("Поиск по задачам, агентам и API…", color = palette.muted) },
            leadingIcon = { Text("⌕", color = palette.muted, style = MaterialTheme.typography.titleLarge) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { query = "" }) { Text("Очистить", color = palette.accent) }
                }
            },
            shape = RoundedCornerShape(17.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = palette.field,
                unfocusedContainerColor = palette.field,
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = palette.stroke,
                focusedTextColor = palette.text,
                unfocusedTextColor = palette.text,
                cursorColor = palette.accent
            )
        )

        if (query.isNotBlank()) {
            val normalized = query.trim().lowercase()
            val actions = listOf(
                Triple("Новая задача", "задач", onTask),
                Triple("Открыть совет", "совет", onCouncil),
                Triple("Командный агент", "агент", onAgent),
                Triple("Интеграции и API", "api", onIntegrations),
                Triple("Интеграции и API", "подключ", onIntegrations),
                Triple("История задач", "истор", onHistory)
            ).filter { normalized in it.second || normalized in it.first.lowercase() }
                .distinctBy { it.first }
            if (actions.isEmpty()) {
                Text("Ничего не найдено. Попробуйте: задача, совет, агент, API или история.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
            } else {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.forEach { item ->
                        OutlinedButton(onClick = item.third, border = BorderStroke(1.dp, palette.stroke)) {
                            Text(item.first, color = palette.text)
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Командный центр", color = palette.text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Ваши модели, агентные инструменты и единый рабочий процесс.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
        }

        Card(
            modifier = Modifier.fillMaxWidth().testTag("workspace.pipeline"),
            colors = CardDefaults.cardColors(containerColor = palette.card),
            border = BorderStroke(1.dp, palette.statusStroke.copy(alpha = 0.75f)),
            shape = RoundedCornerShape(23.dp)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.radialGradient(
                        colors = listOf(Color(0xFF164A2B), Color(0xFF0D2618), palette.card),
                        radius = 650f
                    ))
                    .padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("WORKFLOW PIPELINE", color = palette.accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text("От задачи к проверенному ответу", color = palette.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.weight(1f))
                    Text("LIVE", color = palette.accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PipelineNode(Modifier.weight(1f), "01", "Задача", "Ввод", palette.accent)
                    Box(Modifier.width(8.dp).height(2.dp).background(palette.accent.copy(alpha = 0.85f)))
                    PipelineNode(Modifier.weight(1f), "02", "Эксперты", "3 модели", palette.secondary)
                    Box(Modifier.width(8.dp).height(2.dp).background(palette.accent.copy(alpha = 0.85f)))
                    PipelineNode(Modifier.weight(1f), "03", "Аудит", "Проверка", palette.roleBlue)
                    Box(Modifier.width(8.dp).height(2.dp).background(palette.accent.copy(alpha = 0.85f)))
                    PipelineNode(Modifier.weight(1f), "04", "Итог", "Ответ", palette.roleAmber)
                }
                Button(
                    onClick = onTask,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("workspace.pipeline.start"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk)
                ) {
                    Text("Запустить workflow  →", fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Интеграции", color = palette.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onIntegrations) { Text("Все  →", color = palette.accent) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ProviderTile(
                Modifier.weight(1f), "01 · ОСНОВНОЙ", "Основной эксперт",
                providerModels.getOrElse(0) { "" }, providerReady.getOrElse(0) { false }, palette
            )
            ProviderTile(
                Modifier.weight(1f), "02 · НЕЗАВИСИМЫЙ", "Независимый эксперт",
                providerModels.getOrElse(1) { "" }, providerReady.getOrElse(1) { false }, palette
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ProviderTile(
                Modifier.weight(1f), "03 · АУДИТОР", "Аудитор доказательств",
                providerModels.getOrElse(2) { "" }, providerReady.getOrElse(2) { false }, palette
            )
            ProviderTile(
                Modifier.weight(1f), "04 · КООРДИНАТОР", "Координатор",
                providerModels.getOrElse(3) { "" }, providerReady.getOrElse(3) { false }, palette
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ActionTile(
                Modifier.weight(1f), "Агентный режим", "Инструменты, web и MCP", "◈", onAgent, palette
            )
            ActionTile(
                Modifier.weight(1f), "Последний совет", if (latestResult.isBlank()) "Пока нет завершённых задач" else latestResultTask.take(54), "✧", onCouncil, palette
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            OutlinedButton(
                onClick = onHistory,
                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                border = BorderStroke(1.dp, palette.stroke),
                shape = RoundedCornerShape(13.dp)
            ) { Text("История задач", color = palette.text) }
            OutlinedButton(
                onClick = onIntegrations,
                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                border = BorderStroke(1.dp, palette.stroke),
                shape = RoundedCornerShape(13.dp)
            ) { Text("Настройки API", color = palette.text) }
        }

        if (latestResult.isNotBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = palette.cardRaised,
                shape = RoundedCornerShape(17.dp),
                border = BorderStroke(1.dp, palette.stroke),
                onClick = onOpenLatestResult
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("ПОСЛЕДНИЙ РЕЗУЛЬТАТ", color = palette.accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text(latestResult.take(240), color = palette.text, style = MaterialTheme.typography.bodySmall)
                    Text("Открыть подробный отчёт  →", color = palette.accent, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun PipelineNode(
    modifier: Modifier,
    number: String,
    title: String,
    subtitle: String,
    tint: Color
) {
    val palette = LocalWorkspacePalette.current
    Surface(
        modifier = modifier.heightIn(min = 76.dp),
        color = Color(0xAA08170E),
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f))
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(number, color = tint, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            Text(title, color = palette.text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(subtitle, color = palette.muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun ProviderTile(
    modifier: Modifier,
    eyebrow: String,
    role: String,
    model: String,
    ready: Boolean,
    palette: WorkspacePalette
) {
    Card(
        modifier = modifier.heightIn(min = 108.dp),
        colors = CardDefaults.cardColors(containerColor = palette.card),
        border = BorderStroke(1.dp, if (ready) palette.statusStroke else palette.stroke),
        shape = RoundedCornerShape(17.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(eyebrow, color = palette.accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(role, color = palette.text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2)
            Text(
                if (ready) model.ifBlank { "Модель настроена" }.take(28) else "Требует настройки",
                color = if (ready) palette.muted else palette.roleAmber,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(if (ready) palette.accent else palette.roleAmber, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(if (ready) "Подключён" else "Не настроен", color = if (ready) palette.accent else palette.roleAmber, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun ActionTile(
    modifier: Modifier,
    title: String,
    subtitle: String,
    symbol: String,
    onClick: () -> Unit,
    palette: WorkspacePalette
) {
    Surface(
        modifier = modifier.heightIn(min = 94.dp),
        color = palette.cardRaised,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, palette.stroke),
        onClick = onClick
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(symbol, color = palette.accent, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = palette.text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, color = palette.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
        }
    }
}

@Composable
private fun CouncilBoardScreen(
    latestResult: String,
    latestResultTask: String,
    latestResultMode: Int,
    latestResultAt: Long,
    latestResultFailed: Boolean,
    latestResultInterrupted: Boolean,
    latestResultTruncated: Boolean,
    latestResultDurations: LongArray,
    onStart: () -> Unit,
    onOpenDetails: () -> Unit,
    onContinue: () -> Unit,
    onCopy: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("Battle-card · AI Council", color = palette.accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Text("Совет экспертов", color = palette.text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Три независимых эксперта и отдельный координатор.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
        if (latestResult.isNotBlank()) {
            LatestResultCard(
                task = latestResultTask,
                result = latestResult,
                mode = latestResultMode,
                completedAt = latestResultAt,
                failed = latestResultFailed,
                interrupted = latestResultInterrupted,
                truncated = latestResultTruncated,
                durations = latestResultDurations,
                onCopy = onCopy,
                onOpenDetails = onOpenDetails,
                onContinueDialogue = onContinue
            )
        } else {
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.stroke),
                shape = RoundedCornerShape(21.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Команда готова к анализу", color = palette.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    RoleCard(Modifier.fillMaxWidth(), "01", "Основной эксперт", "Предлагает решение", palette.accent)
                    RoleCard(Modifier.fillMaxWidth(), "02", "Независимый эксперт", "Ищет альтернативный подход", palette.secondary)
                    RoleCard(Modifier.fillMaxWidth(), "03", "Аудитор доказательств", "Проверяет факты и расчёты", palette.roleBlue)
                    RoleCard(Modifier.fillMaxWidth(), "04", "Координатор", "Сводит ответы и разногласия", palette.roleAmber)
                    Button(
                        onClick = onStart,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Создать первую задачу  →", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun IntegrationsHub(
    configuredProviders: Int,
    providerModels: List<String>,
    providerReady: List<Boolean>,
    onManage: () -> Unit,
    onAgent: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("INTEGRATIONS", color = palette.accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Text("Подключения", color = palette.text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("$configuredProviders из 4 AI-слотов настроено. API-ключи остаются в локальном хранилище приложения.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ProviderTile(Modifier.weight(1f), "01 · MAIN", "Основной эксперт", providerModels.getOrElse(0) { "" }, providerReady.getOrElse(0) { false }, palette)
            ProviderTile(Modifier.weight(1f), "02 · SECOND", "Независимый эксперт", providerModels.getOrElse(1) { "" }, providerReady.getOrElse(1) { false }, palette)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ProviderTile(Modifier.weight(1f), "03 · AUDIT", "Аудитор доказательств", providerModels.getOrElse(2) { "" }, providerReady.getOrElse(2) { false }, palette)
            ProviderTile(Modifier.weight(1f), "04 · COORDINATOR", "Координатор", providerModels.getOrElse(3) { "" }, providerReady.getOrElse(3) { false }, palette)
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = palette.card),
            border = BorderStroke(1.dp, palette.stroke),
            shape = RoundedCornerShape(19.dp)
        ) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("АГЕНТНЫЕ ИНСТРУМЕНТЫ", color = palette.accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text("Калькулятор · Web search · Чтение страниц · MCP", color = palette.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("MCP-серверы и ключи поисковых сервисов настраиваются в командном центре агента.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onAgent, border = BorderStroke(1.dp, palette.statusStroke)) {
                    Text("Открыть командный центр агента  →", color = palette.accent)
                }
            }
        }
        Button(
            onClick = onManage,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk),
            shape = RoundedCornerShape(15.dp)
        ) { Text("Настроить API-подключения  →", fontWeight = FontWeight.Bold) }
        Text("Сохранение и проверка endpoint, модели, ролей экспертов, лимитов и резервной копии выполняются в существующем разделе настроек.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LatestResultCard(
    task: String,
    result: String,
    mode: Int,
    completedAt: Long,
    failed: Boolean,
    interrupted: Boolean,
    truncated: Boolean,
    durations: LongArray,
    onCopy: () -> Unit,
    onOpenDetails: () -> Unit,
    onContinueDialogue: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    var expanded by rememberSaveable(completedAt) { mutableStateOf(false) }
    var showExpertDetails by rememberSaveable(completedAt) { mutableStateOf(false) }
    val structuredResult = remember(task, result, mode) {
        CouncilResultModel.parse(task, mode, result, durations)
    }
    val roleCount = structuredResult.experts.size + if (structuredResult.coordinator != null) 1 else 0
    val previewLimit = 1500
    val needsExpansion = result.length > previewLimit
    val visibleText = if (expanded || !needsExpansion) result else result.take(previewLimit).trimEnd() + "…"
    val stateLabel = when {
        interrupted -> "Остановлено · частичный ответ сохранён"
        failed -> "Завершено с предупреждением"
        else -> "Ответ готов"
    }
    val stateColor = when {
        interrupted || failed -> palette.roleAmber
        else -> palette.accent
    }
    val dateLabel = if (completedAt > 0L) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(completedAt))
    } else {
        "Время не указано"
    }

    Card(
        modifier = Modifier.fillMaxWidth().testTag("workspace.latestResult"),
        colors = CardDefaults.cardColors(containerColor = palette.card),
        border = BorderStroke(1.dp, palette.stroke),
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "Последний результат",
                    color = palette.text,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "$dateLabel · ${Modes.getOrElse(mode) { "Совет" }}",
                    color = palette.muted,
                    style = MaterialTheme.typography.labelSmall
                )
                Surface(
                    modifier = Modifier.align(Alignment.Start),
                    color = stateColor.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, stateColor.copy(alpha = 0.35f))
                ) {
                    Text(
                        stateLabel,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        color = stateColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (task.isNotBlank()) {
                Text(
                    task.take(240) + if (task.length > 240) "…" else "",
                    color = palette.muted,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
            }

            HorizontalDivider(color = palette.stroke)

            SelectionContainer {
                Text(
                    visibleText,
                    color = palette.text,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            if (truncated) {
                Text(
                    "Краткая копия результата ограничена по размеру. Полный текст сохранён в истории.",
                    color = palette.muted,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (roleCount > 0) {
                TextButton(
                    onClick = { showExpertDetails = !showExpertDetails },
                    modifier = Modifier.testTag("workspace.latestResult.expertsToggle")
                ) {
                    Text(
                        if (showExpertDetails) "Скрыть ответы команды" else "Показать ответы команды · $roleCount",
                        color = palette.accent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (showExpertDetails) {
                    Column(
                        Modifier.testTag("workspace.latestResult.experts"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        structuredResult.experts.forEachIndexed { index, expert ->
                            ExpertSummaryCard(
                                expert = expert,
                                testTag = "workspace.latestResult.expert.$index"
                            )
                        }
                        structuredResult.coordinator?.let { coordinator ->
                            ExpertSummaryCard(
                                expert = coordinator,
                                testTag = "workspace.latestResult.coordinator"
                            )
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.stroke)
                ) {
                    Text(if (truncated) "Копировать фрагмент" else "Копировать", color = palette.text)
                }
                Button(
                    onClick = onOpenDetails,
                    modifier = Modifier.weight(1.35f).heightIn(min = 48.dp)
                        .testTag("workspace.latestResult.details"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.accentInk
                    )
                ) {
                    Text("Отчёт экспертов", fontWeight = FontWeight.SemiBold)
                }
            }

            if (needsExpansion) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        if (expanded) "Свернуть результат" else "Показать весь итог",
                        color = palette.accent
                    )
                }
            }

            OutlinedButton(
                onClick = onContinueDialogue,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .testTag("workspace.latestResult.continue"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.stroke)
            ) {
                Text("Продолжить диалог с экспертом", color = palette.text)
            }
        }
    }
}

@Composable
private fun ExpertSummaryCard(
    expert: CouncilResultModel.ExpertResult,
    testTag: String
) {
    val palette = LocalWorkspacePalette.current
    var expanded by rememberSaveable(expert.heading, expert.role) { mutableStateOf(false) }
    val bodyLimit = 650
    val fullText = expert.text ?: ""
    val shouldTruncate = fullText.length > bodyLimit
    val visibleText = if (expanded || !shouldTruncate) fullText else fullText.take(bodyLimit).trimEnd() + "…"
    val statusLabel = when (expert.status) {
        "error" -> "Ошибка этапа"
        "partial" -> "Частичный ответ"
        "interrupted" -> "Прервано"
        else -> "Завершено"
    }
    val statusColor = when (expert.status) {
        "error", "interrupted" -> palette.roleAmber
        "partial" -> palette.roleBlue
        else -> if (expert.coordinator) palette.secondary else palette.accent
    }

    Card(
        modifier = Modifier.fillMaxWidth().testTag(testTag),
        colors = CardDefaults.cardColors(containerColor = palette.cardRaised),
        border = BorderStroke(1.dp, palette.stroke),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(
                expert.role ?: "Эксперт",
                color = if (expert.coordinator) palette.secondary else palette.text,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                expert.heading ?: expert.role ?: "Ответ",
                color = palette.muted,
                style = MaterialTheme.typography.labelSmall
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = statusColor.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.3f))
                ) {
                    Text(
                        statusLabel,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        color = statusColor,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (expert.durationMs >= 0L) {
                    Text(
                        String.format(java.util.Locale.ROOT, "%.1f с", expert.durationMs / 1000.0),
                        color = palette.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (expert.truncated) {
                    Text(
                        "Есть обрезка",
                        color = palette.roleAmber,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            SelectionContainer {
                Text(
                    visibleText.ifBlank { "Текст этого этапа отсутствует." },
                    color = palette.text,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (expert.markers.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    expert.markers.forEach { marker ->
                        Surface(
                            color = palette.field,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, palette.stroke)
                        ) {
                            Text(
                                marker,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                color = palette.muted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
            if (shouldTruncate) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        if (expanded) "Свернуть ответ" else "Развернуть ответ",
                        color = palette.accent
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(configuredProviders: Int) {
    val palette = LocalWorkspacePalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(42.dp).background(
                Brush.linearGradient(listOf(palette.accent, Color(0xFF8FA8FF))),
                RoundedCornerShape(14.dp)
            ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "AI",
                color = if (palette == LightPalette) Color.White else Color(0xFF071A20),
                fontWeight = FontWeight.ExtraBold
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                "AI COUNCIL",
                color = palette.text,
                fontWeight = FontWeight.ExtraBold,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "MULTI-AGENT WORKSPACE",
                color = palette.muted,
                style = MaterialTheme.typography.labelSmall
            )
        }
        Spacer(Modifier.weight(1f))
        Surface(
            color = palette.statusBackground,
            shape = CircleShape,
            border = BorderStroke(1.dp, palette.statusStroke)
        ) {
            Text(
                "МОДЕЛИ $configuredProviders/4",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                color = palette.accent,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun RoleCard(
    modifier: Modifier,
    number: String,
    title: String,
    detail: String,
    accent: Color
) {
    val palette = LocalWorkspacePalette.current
    Card(
        modifier = modifier.heightIn(min = 82.dp),
        colors = CardDefaults.cardColors(containerColor = palette.card),
        border = BorderStroke(1.dp, palette.stroke),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                Modifier.size(29.dp)
                    .background(accent.copy(alpha = 0.16f), RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    number,
                    color = accent,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    color = palette.text,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(detail, color = palette.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
