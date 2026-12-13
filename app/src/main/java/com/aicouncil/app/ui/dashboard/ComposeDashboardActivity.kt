package com.aicouncil.app.ui.dashboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aicouncil.app.AgentActivity
import com.aicouncil.app.MainActivity
import com.aicouncil.app.UiThemePolicy
import java.text.DateFormat
import java.util.Date
import kotlin.math.cos
import kotlin.math.sin

private data class WorkspacePalette(
    val background: Color,
    val backgroundGlow: Color,
    val card: Color,
    val cardGradientEnd: Color,
    val cardRaised: Color,
    val field: Color,
    val accent: Color,
    val accentDeep: Color,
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
    val roleAmber: Color,
    val isDark: Boolean
)

private val DarkPalette = WorkspacePalette(
    background = Color(0xFF070D0A),
    backgroundGlow = Color(0xFF103322),
    card = Color(0xFF0E1813),
    cardGradientEnd = Color(0xFF0A120E),
    cardRaised = Color(0xFF13221B),
    field = Color(0xFF09110D),
    accent = Color(0xFF2EE58B),
    accentDeep = Color(0xFF10B981),
    accentInk = Color(0xFF041A0E),
    secondary = Color(0xFF6EE7B7),
    text = Color(0xFFECF5F0),
    muted = Color(0xFF86A396),
    stroke = Color(0xFF1D3429),
    statusBackground = Color(0xFF102A1E),
    statusStroke = Color(0xFF23523B),
    disabled = Color(0xFF1A2922),
    disabledInk = Color(0xFF637D70),
    roleBlue = Color(0xFF5EEAD4),
    roleAmber = Color(0xFFFBBF24),
    isDark = true
)

private val LightPalette = WorkspacePalette(
    background = Color(0xFFF3F8F5),
    backgroundGlow = Color(0xFFDDF3E8),
    card = Color(0xFFFFFFFF),
    cardGradientEnd = Color(0xFFF7FBF9),
    cardRaised = Color(0xFFEAF3EE),
    field = Color(0xFFF0F6F2),
    accent = Color(0xFF087855),
    accentDeep = Color(0xFF059669),
    accentInk = Color(0xFFFFFFFF),
    secondary = Color(0xFF0D9488),
    text = Color(0xFF0F241A),
    muted = Color(0xFF4F6B5D),
    stroke = Color(0xFFD0E2D9),
    statusBackground = Color(0xFFE3F5EC),
    statusStroke = Color(0xFFB3DFCA),
    disabled = Color(0xFFDCE7E1),
    disabledInk = Color(0xFF668073),
    roleBlue = Color(0xFF0F766E),
    roleAmber = Color(0xFFB45309),
    isDark = false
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
                            startActivity(Intent(this, MainActivity::class.java).apply {
                                putExtra("workspace_screen", 0)
                                putExtra("workspace_open_latest_result", true)
                            })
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
    onTaskChange: (String) -> Unit,
    onModeChange: (Int) -> Unit,
    onWebSearchChange: (Boolean) -> Unit,
    onRun: (String, Int, Boolean) -> Unit,
    onOpenLatestResult: () -> Unit,
    onCopyLatestResult: (String) -> Unit,
    onImport: () -> Unit,
    onSection: (Int) -> Unit,
    onAgent: () -> Unit
) {
    val palette = LocalWorkspacePalette.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.backgroundGlow.copy(alpha = if (palette.isDark) 0.55f else 0.7f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.08f),
                        radius = size.width * 0.95f
                    ),
                    radius = size.width * 0.95f,
                    center = Offset(size.width * 0.5f, size.height * 0.08f)
                )
            }
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                FloatingNavBar(
                    onSection = onSection,
                    onAgent = onAgent
                )
            }
        ) { bars ->
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
                    .padding(top = bars.calculateTopPadding())
                    .padding(bottom = bars.calculateBottomPadding())
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Header(
                    configuredProviders = configuredProviders,
                    onOpenConnections = { onSection(2) },
                    onOpenAgent = onAgent
                )

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "Рабочее пространство",
                        style = MaterialTheme.typography.headlineSmall,
                        color = palette.text,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    )
                    Text(
                        "Новая задача · независимый анализ · сводный вывод",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }

                // Task Composer Card with AgentOS dot-matrix emerald glow
                EmeraldGlowCard(
                    highlighted = true,
                    cornerRadius = 22
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "ВАША ЗАДАЧА",
                                color = palette.accent,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            Spacer(Modifier.weight(1f))
                            Surface(
                                color = palette.field,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, palette.stroke)
                            ) {
                                Text(
                                    "${task.length} / 100 000",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    color = palette.muted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }

                        OutlinedTextField(
                            value = task,
                            onValueChange = onTaskChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 140.dp)
                                .testTag("workspace.taskInput"),
                            placeholder = {
                                Text(
                                    "Опишите задачу, вопрос или ситуацию…",
                                    color = palette.muted.copy(alpha = 0.78f)
                                )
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
                                modifier = Modifier
                                    .weight(0.95f)
                                    .heightIn(min = 50.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, palette.stroke),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = palette.cardRaised,
                                    contentColor = palette.text
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    "＋ Материалы",
                                    color = palette.text,
                                    maxLines = 1,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Surface(
                                modifier = Modifier.weight(1.15f),
                                color = palette.cardRaised,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (webSearch) palette.accent.copy(alpha = 0.45f) else palette.stroke
                                )
                            ) {
                                Row(
                                    Modifier.padding(
                                        start = 11.dp,
                                        end = 6.dp,
                                        top = 5.dp,
                                        bottom = 5.dp
                                    ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Веб-поиск",
                                            color = palette.text,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            if (localOnlyMode) "Заблокирован локальным режимом"
                                            else "Внешние источники",
                                            color = palette.muted,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Switch(
                                        checked = webSearch,
                                        enabled = !localOnlyMode,
                                        onCheckedChange = onWebSearchChange,
                                        modifier = Modifier.testTag("workspace.webSearch"),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = palette.accentDeep,
                                            checkedBorderColor = palette.accent,
                                            uncheckedThumbColor = palette.muted,
                                            uncheckedTrackColor = palette.field,
                                            uncheckedBorderColor = palette.stroke
                                        )
                                    )
                                }
                            }
                        }

                        Text(
                            if (localOnlyMode) {
                                "Включён строгий локальный режим. Поисковые запросы не отправляются внешним сервисам."
                            } else {
                                "Импорт PDF, DOCX, XLSX и фото использует модуль OCR. Поисковая фраза отправляется внешним сервисам только при включённом переключателе."
                            },
                            color = palette.muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                // Mode / Pipeline Selector Card
                EmeraldGlowCard(
                    highlighted = false,
                    cornerRadius = 22
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "РЕЖИМ АНАЛИЗА",
                                color = palette.accent,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "5 вариантов",
                                color = palette.muted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Modes.forEachIndexed { index, label ->
                                val isSelected = mode == index
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { onModeChange(index) },
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .testTag("workspace.mode.$index"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = palette.field,
                                        labelColor = palette.muted,
                                        selectedContainerColor = palette.statusBackground,
                                        selectedLabelColor = palette.accent
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSelected,
                                        borderColor = palette.stroke,
                                        selectedBorderColor = palette.accent.copy(alpha = 0.7f),
                                        borderWidth = 1.dp,
                                        selectedBorderWidth = 1.2.dp
                                    ),
                                    label = {
                                        Text(
                                            label,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                )
                            }
                        }
                        Text(
                            ModeHints[mode.coerceIn(0, ModeHints.lastIndex)],
                            color = palette.muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                // Pipeline Nodes ("Состав команды")
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Состав команды",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.text,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.weight(1f))
                        Surface(
                            color = palette.statusBackground,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, palette.statusStroke)
                        ) {
                            Text(
                                "4 роли",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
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

                // Primary Emerald Gradient CTA
                val runEnabled = task.isNotBlank()
                Button(
                    onClick = { onRun(task.trim(), mode, webSearch && !localOnlyMode) },
                    enabled = runEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("workspace.run"),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = palette.accentInk,
                        disabledContainerColor = palette.disabled,
                        disabledContentColor = palette.disabledInk
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .then(
                                if (runEnabled) {
                                    Modifier.background(
                                        Brush.horizontalGradient(
                                            listOf(palette.accent, palette.accentDeep)
                                        ),
                                        RoundedCornerShape(16.dp)
                                    )
                                } else {
                                    Modifier.background(
                                        palette.disabled,
                                        RoundedCornerShape(16.dp)
                                    )
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Запустить совет  →",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (runEnabled) palette.accentInk else palette.disabledInk
                        )
                    }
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
                        onCopy = { onCopyLatestResult(latestResult) },
                        onOpenDetails = onOpenLatestResult
                    )
                }

                EmeraldGlowCard(
                    highlighted = false,
                    cornerRadius = 18
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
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
                        OutlinedButton(
                            onClick = { onSection(1) },
                            border = BorderStroke(1.dp, palette.statusStroke),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = palette.statusBackground,
                                contentColor = palette.accent
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("История", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun EmeraldGlowCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    cornerRadius: Int = 22,
    content: @Composable () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    val shape = RoundedCornerShape(cornerRadius.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .drawBehind {
                // Top-right radial emerald glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.accent.copy(alpha = if (highlighted) 0.14f else 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.92f, size.height * 0.08f),
                        radius = size.width * 0.55f
                    ),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.92f, size.height * 0.08f)
                )
                // Signature dot-matrix pixel grid in the top-right corner
                if (palette.isDark) {
                    val cols = 7
                    val rows = 5
                    val step = 7.dp.toPx()
                    val dotRadius = 1.1.dp.toPx()
                    val startX = size.width - (cols * step) - 10.dp.toPx()
                    val startY = 10.dp.toPx()
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            val fade = ((c + 1f) / cols) * (1f - (r.toFloat() / rows))
                            if (fade > 0.12f) {
                                drawCircle(
                                    color = palette.accent.copy(alpha = fade * (if (highlighted) 0.28f else 0.18f)),
                                    radius = dotRadius,
                                    center = Offset(startX + c * step, startY + r * step)
                                )
                            }
                        }
                    }
                }
            },
        color = palette.card,
        shape = shape,
        border = BorderStroke(
            1.dp,
            if (highlighted) palette.accent.copy(alpha = 0.28f) else palette.stroke
        )
    ) {
        Box(
            modifier = Modifier.background(
                Brush.verticalGradient(
                    listOf(
                        palette.card.copy(alpha = 0.95f),
                        palette.cardGradientEnd.copy(alpha = 0.98f)
                    )
                )
            )
        ) {
            content()
        }
    }
}

@Composable
private fun FloatingNavBar(
    onSection: (Int) -> Unit,
    onAgent: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = if (palette.isDark) Color(0xFF0C1510) else palette.card,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, palette.stroke),
            shadowElevation = 10.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                NavBarButton(
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "Открыт раздел Штаб" },
                    label = "Штаб",
                    selected = true,
                    iconType = 0,
                    onClick = {}
                )
                NavBarButton(
                    modifier = Modifier.weight(1f),
                    label = "История",
                    selected = false,
                    iconType = 1,
                    onClick = { onSection(1) }
                )
                NavBarButton(
                    modifier = Modifier.weight(1f),
                    label = "Подключения",
                    selected = false,
                    iconType = 2,
                    onClick = { onSection(2) }
                )
                NavBarButton(
                    modifier = Modifier.weight(1f),
                    label = "Агент",
                    selected = false,
                    iconType = 3,
                    onClick = onAgent
                )
            }
        }
    }
}

@Composable
private fun NavBarButton(
    modifier: Modifier,
    label: String,
    selected: Boolean,
    iconType: Int,
    onClick: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    val tint = if (selected) palette.accent else palette.muted
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (selected) {
                    Modifier
                        .background(palette.statusBackground)
                        .border(1.dp, palette.statusStroke, RoundedCornerShape(18.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(modifier = Modifier.size(18.dp)) {
            val strokeWidth = 1.7.dp.toPx()
            val w = size.width
            val h = size.height
            when (iconType) {
                0 -> {
                    // Dashboard 2x2 rounded grid
                    val boxSize = w * 0.36f
                    val gap = w * 0.28f
                    val r = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                    drawRoundRect(tint, Offset(0f, 0f), Size(boxSize, boxSize), r, style = Stroke(strokeWidth))
                    drawRoundRect(tint, Offset(boxSize + gap, 0f), Size(boxSize, boxSize), r, style = Stroke(strokeWidth))
                    drawRoundRect(tint, Offset(0f, boxSize + gap), Size(boxSize, boxSize), r, style = Stroke(strokeWidth))
                    drawRoundRect(tint, Offset(boxSize + gap, boxSize + gap), Size(boxSize, boxSize), r, style = Stroke(strokeWidth))
                }
                1 -> {
                    // History clock
                    drawCircle(tint, radius = w * 0.44f, style = Stroke(strokeWidth))
                    drawLine(tint, Offset(w * 0.5f, h * 0.26f), Offset(w * 0.5f, h * 0.52f), strokeWidth, StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.5f, h * 0.52f), Offset(w * 0.70f, h * 0.62f), strokeWidth, StrokeCap.Round)
                }
                2 -> {
                    // Connections / sliders
                    drawLine(tint, Offset(w * 0.1f, h * 0.3f), Offset(w * 0.9f, h * 0.3f), strokeWidth, StrokeCap.Round)
                    drawCircle(tint, radius = 2.6.dp.toPx(), center = Offset(w * 0.35f, h * 0.3f))
                    drawLine(tint, Offset(w * 0.1f, h * 0.7f), Offset(w * 0.9f, h * 0.7f), strokeWidth, StrokeCap.Round)
                    drawCircle(tint, radius = 2.6.dp.toPx(), center = Offset(w * 0.65f, h * 0.7f))
                }
                else -> {
                    // Agent spark/bolt
                    val path = Path().apply {
                        moveTo(w * 0.5f, h * 0.08f)
                        lineTo(w * 0.62f, h * 0.38f)
                        lineTo(w * 0.92f, h * 0.5f)
                        lineTo(w * 0.62f, h * 0.62f)
                        lineTo(w * 0.5f, h * 0.92f)
                        lineTo(w * 0.38f, h * 0.62f)
                        lineTo(w * 0.08f, h * 0.5f)
                        lineTo(w * 0.38f, h * 0.38f)
                        close()
                    }
                    drawPath(path, tint, style = Stroke(strokeWidth))
                }
            }
        }
        Text(
            label,
            color = if (selected) palette.text else palette.muted,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
    onCopy: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    var expanded by rememberSaveable(completedAt) { mutableStateOf(false) }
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

    EmeraldGlowCard(
        modifier = Modifier.testTag("workspace.latestResult"),
        highlighted = !failed && !interrupted,
        cornerRadius = 22
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Последний результат",
                        color = palette.text,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "$dateLabel · ${Modes.getOrElse(mode) { "Совет" }}",
                        color = palette.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Surface(
                    modifier = Modifier.align(Alignment.Start),
                    color = stateColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, stateColor.copy(alpha = 0.38f))
                ) {
                    Text(
                        stateLabel,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.stroke),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = palette.cardRaised,
                        contentColor = palette.text
                    )
                ) {
                    Text(
                        if (truncated) "Копировать фрагмент" else "Копировать",
                        color = palette.text
                    )
                }
                Button(
                    onClick = onOpenDetails,
                    modifier = Modifier
                        .weight(1.35f)
                        .heightIn(min = 48.dp)
                        .testTag("workspace.latestResult.details"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.accentInk
                    )
                ) {
                    Text("Подробные ответы", fontWeight = FontWeight.Bold)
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
        }
    }
}

@Composable
private fun Header(
    configuredProviders: Int,
    onOpenConnections: () -> Unit,
    onOpenAgent: () -> Unit
) {
    val palette = LocalWorkspacePalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Geometric AgentOS starburst emblem
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.statusBackground)
                .border(1.dp, palette.statusStroke, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(22.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outer = size.minDimension * 0.45f
                val inner = size.minDimension * 0.14f
                for (i in 0 until 8) {
                    val angle = Math.toRadians((i * 45).toDouble())
                    val sx = cx + (inner * cos(angle)).toFloat()
                    val sy = cy + (inner * sin(angle)).toFloat()
                    val ex = cx + (outer * cos(angle)).toFloat()
                    val ey = cy + (outer * sin(angle)).toFloat()
                    drawLine(
                        color = if (i % 2 == 0) palette.accent else palette.text,
                        start = Offset(sx, sy),
                        end = Offset(ex, ey),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                "AI COUNCIL",
                color = palette.text,
                fontWeight = FontWeight.ExtraBold,
                style = MaterialTheme.typography.titleMedium,
                letterSpacing = 0.5.sp
            )
            Text(
                "MULTI-AGENT OS",
                color = palette.muted,
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 0.9.sp
            )
        }
        Spacer(Modifier.weight(1f))
        Surface(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onOpenConnections),
            color = palette.statusBackground,
            shape = CircleShape,
            border = BorderStroke(1.dp, palette.statusStroke)
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (configuredProviders > 0) palette.accent else palette.roleAmber)
                )
                Text(
                    "МОДЕЛИ $configuredProviders/4",
                    color = palette.accent,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.width(7.dp))
        Surface(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .clickable(onClick = onOpenAgent),
            color = palette.cardRaised,
            shape = RoundedCornerShape(11.dp),
            border = BorderStroke(1.dp, palette.stroke)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    "↗",
                    color = palette.accent,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall
                )
            }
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
    Surface(
        modifier = modifier.heightIn(min = 84.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.stroke),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.12f), Color.Transparent),
                            center = Offset(size.width * 0.9f, size.height * 0.15f),
                            radius = size.width * 0.45f
                        ),
                        radius = size.width * 0.45f,
                        center = Offset(size.width * 0.9f, size.height * 0.15f)
                    )
                }
                .padding(11.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                Modifier
                    .size(30.dp)
                    .background(accent.copy(alpha = 0.15f), RoundedCornerShape(9.dp))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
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
                Text(
                    detail,
                    color = palette.muted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
