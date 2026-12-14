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
    background = Color(0xFF090D12),
    card = Color(0xFF141B23),
    cardRaised = Color(0xFF19232D),
    field = Color(0xFF0E151D),
    accent = Color(0xFF72E8CF),
    accentInk = Color(0xFF06231F),
    secondary = Color(0xFFB8A7FF),
    text = Color(0xFFF2F5F7),
    muted = Color(0xFF9AA9B8),
    stroke = Color(0xFF2B3947),
    statusBackground = Color(0xFF16362F),
    statusStroke = Color(0xFF2D6656),
    disabled = Color(0xFF34434D),
    disabledInk = Color(0xFF93A3AE),
    roleBlue = Color(0xFF8DB8FF),
    roleAmber = Color(0xFFFFC27A)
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

        configuredProviders = (0..3).count { index ->
            !settings.getString("url$index", "").isNullOrBlank() &&
                !settings.getString("model$index", "").isNullOrBlank()
        }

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

    Scaffold(
        containerColor = palette.background,
        bottomBar = {
            NavigationBar(containerColor = palette.card) {
                NavigationBarItem(
                    selected = true,
                    onClick = {},
                    icon = { Text("⌂") },
                    label = { Text("Штаб") },
                    modifier = Modifier.semantics { contentDescription = "Открыт раздел Штаб" }
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onSection(1) },
                    icon = { Text("◷") },
                    label = { Text("История") }
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onSection(2) },
                    icon = { Text("⚙") },
                    label = { Text("Подключения") }
                )
                NavigationBarItem(
                    selected = false,
                    onClick = onAgent,
                    icon = { Text("↗") },
                    label = { Text("Агент") }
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
