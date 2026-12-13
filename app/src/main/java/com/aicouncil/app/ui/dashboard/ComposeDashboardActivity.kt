package com.aicouncil.app.ui.dashboard

import android.content.Intent
import android.os.Bundle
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.aicouncil.app.AgentActivity
import com.aicouncil.app.MainActivity

private val Bg = Color(0xFF090D12)
private val CardBg = Color(0xFF141B23)
private val FieldBg = Color(0xFF0E151D)
private val Accent = Color(0xFF72E8CF)
private val Violet = Color(0xFFB8A7FF)
private val Ink = Color(0xFFF2F5F7)
private val Muted = Color(0xFF9AA9B8)
private val Stroke = Color(0xFF2B3947)
private val Modes = listOf("Быстрый", "Совет", "Проверка", "Разбор", "Авто")
private val ModeHints = listOf(
    "Один ИИ отвечает быстро.",
    "Три независимых эксперта и отдельный координатор.",
    "Два ИИ проверяют ответ и ищут ошибки.",
    "Три эксперта, взаимная критика и итог координатора.",
    "Стратегия выбирается по содержанию задачи."
)

/** Главный экран AI Council — сразу рабочая форма, не welcome/marketing page. */
class ComposeDashboardActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 13, 18)
        window.navigationBarColor = android.graphics.Color.rgb(9, 13, 18)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    onPrimary = Color(0xFF06231F),
                    secondary = Violet,
                    background = Bg,
                    surface = CardBg,
                    surfaceVariant = Color(0xFF19232D),
                    onSurface = Ink,
                    onSurfaceVariant = Muted
                )
            ) {
                WorkspaceScreen(
                    onRun = { task, mode, web ->
                        startActivity(Intent(this, MainActivity::class.java).apply {
                            putExtra("workspace_screen", 0)
                            putExtra("workspace_task", task)
                            putExtra("workspace_mode", mode)
                            putExtra("workspace_web_search", web)
                            putExtra("workspace_auto_run", true)
                        })
                    },
                    onImport = {
                        startActivity(Intent(this, MainActivity::class.java).apply {
                            putExtra("workspace_screen", 0)
                            putExtra("workspace_open_import", true)
                        })
                    },
                    onSection = { section ->
                        startActivity(Intent(this, MainActivity::class.java).apply {
                            putExtra("workspace_screen", section)
                        })
                    },
                    onAgent = { startActivity(Intent(this, AgentActivity::class.java)) }
                )
            }
        }
    }
}

@Composable
private fun WorkspaceScreen(
    onRun: (String, Int, Boolean) -> Unit,
    onImport: () -> Unit,
    onSection: (Int) -> Unit,
    onAgent: () -> Unit
) {
    var task by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableIntStateOf(1) }
    var webSearch by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF111820)) {
                NavigationBarItem(true, onClick = {}, icon = { Text("⌂") }, label = { Text("Штаб") })
                NavigationBarItem(false, onClick = { onSection(1) }, icon = { Text("◷") }, label = { Text("История") })
                NavigationBarItem(false, onClick = { onSection(2) }, icon = { Text("⚙") }, label = { Text("Подключения") })
                NavigationBarItem(false, onClick = onAgent, icon = { Text("↗") }, label = { Text("Агент") })
            }
        }
    ) { bars ->
        Column(
            Modifier.fillMaxSize().imePadding()
                .padding(top = bars.calculateTopPadding())
                .padding(bottom = bars.calculateBottomPadding())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Header()

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Рабочее пространство", style = MaterialTheme.typography.headlineMedium, color = Ink, fontWeight = FontWeight.Bold)
                Text("Новая задача · независимый анализ · сводный вывод", style = MaterialTheme.typography.bodyMedium, color = Muted)
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                border = BorderStroke(1.dp, Stroke),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("ВАША ЗАДАЧА", color = Accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("${task.length} / 100 000", color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedTextField(
                        value = task,
                        onValueChange = { if (it.length <= 100000) task = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 145.dp),
                        placeholder = { Text("Опишите задачу, вопрос или ситуацию…", color = Muted) },
                        minLines = 5,
                        maxLines = 9,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = FieldBg,
                            unfocusedContainerColor = FieldBg,
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = Stroke,
                            focusedTextColor = Ink,
                            unfocusedTextColor = Ink,
                            cursorColor = Accent
                        )
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = onImport,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(13.dp),
                            border = BorderStroke(1.dp, Stroke),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text("＋ Материалы", color = Ink, maxLines = 1)
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            color = Color(0xFF19232D),
                            shape = RoundedCornerShape(13.dp),
                            border = BorderStroke(1.dp, Stroke)
                        ) {
                            Row(
                                Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Веб-поиск", color = Ink, style = MaterialTheme.typography.labelLarge)
                                    Text("Внешние источники", color = Muted, style = MaterialTheme.typography.labelSmall)
                                }
                                Switch(checked = webSearch, onCheckedChange = { webSearch = it })
                            }
                        }
                    }
                    Text(
                        "Импорт PDF, DOCX, XLSX и фото использует существующий модуль OCR. Веб-поиск передаёт поисковую фразу внешним сервисам.",
                        color = Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                border = BorderStroke(1.dp, Stroke),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("РЕЖИМ АНАЛИЗА", color = Accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("5 вариантов", color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Modes.forEachIndexed { index, label ->
                            FilterChip(
                                selected = mode == index,
                                onClick = { mode = index },
                                label = { Text(label, fontWeight = if (mode == index) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                    }
                    Text(ModeHints[mode], color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Состав команды", style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text("4 роли", style = MaterialTheme.typography.labelSmall, color = Muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    RoleCard(Modifier.weight(1f), "01", "Основной эксперт", "Решает задачу", Accent)
                    RoleCard(Modifier.weight(1f), "02", "Независимый", "Проверяет отдельно", Violet)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    RoleCard(Modifier.weight(1f), "03", "Аудитор", "Ищет ошибки и пробелы", Color(0xFF8DB8FF))
                    RoleCard(Modifier.weight(1f), "04", "Координатор", "Сводит ответы", Color(0xFFFFC27A))
                }
            }

            Button(
                onClick = { onRun(task.trim(), mode, webSearch) },
                enabled = task.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = Color(0xFF06231F),
                    disabledContainerColor = Color(0xFF34434D),
                    disabledContentColor = Color(0xFF93A3AE)
                )
            ) {
                Text("Запустить совет  →", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }

            Text("Провайдеры и API-ключи настраиваются во вкладке «Подключения».", color = Muted, style = MaterialTheme.typography.bodySmall)

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF19232D)),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Продолжить работу", color = Ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        Text("История задач и сохранённые проекты.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = { onSection(1) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B3947), contentColor = Ink), shape = RoundedCornerShape(12.dp)) {
                        Text("История")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Header() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(42.dp).background(
                Brush.linearGradient(listOf(Accent, Color(0xFF8FA8FF))),
                RoundedCornerShape(14.dp)
            ),
            contentAlignment = Alignment.Center
        ) {
            Text("AI", color = Color(0xFF071A20), fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("AI COUNCIL", color = Ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
            Text("MULTI-AGENT WORKSPACE", color = Muted, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.weight(1f))
        Surface(color = Color(0xFF16362F), shape = CircleShape, border = BorderStroke(1.dp, Color(0xFF2D6656))) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).background(Accent, CircleShape))
                Text("ГОТОВ", color = Accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RoleCard(modifier: Modifier, number: String, title: String, detail: String, accent: Color) {
    Card(
        modifier = modifier.heightIn(min = 82.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = BorderStroke(1.dp, Stroke),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(29.dp).background(accent.copy(alpha = 0.16f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                Text(number, color = accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
