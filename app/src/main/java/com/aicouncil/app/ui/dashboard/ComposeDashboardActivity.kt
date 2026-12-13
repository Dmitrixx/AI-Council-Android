package com.aicouncil.app.ui.dashboard

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aicouncil.app.AgentActivity
import com.aicouncil.app.MainActivity

/** Unified Material 3 entry point. Existing council and agent engines stay intact. */
class ComposeDashboardActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 13, 18)
        window.navigationBarColor = android.graphics.Color.rgb(9, 13, 18)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF72E8CF),
                    onPrimary = Color(0xFF06231F),
                    secondary = Color(0xFFB8A7FF),
                    background = Color(0xFF090D12),
                    surface = Color(0xFF141B23),
                    surfaceVariant = Color(0xFF202A35),
                    onSurface = Color(0xFFF2F5F7),
                    onSurfaceVariant = Color(0xFFB2BEC9)
                )
            ) {
                DashboardScreen(
                    onOpenCouncil = { startActivity(Intent(this, MainActivity::class.java)) },
                    onOpenAgent = { startActivity(Intent(this, AgentActivity::class.java)) }
                )
            }
        }
    }
}

@Composable
private fun DashboardScreen(onOpenCouncil: () -> Unit, onOpenAgent: () -> Unit) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF111820)) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Text("⌂", fontWeight = FontWeight.Bold) },
                        label = { Text("Главная") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Text("✦", fontWeight = FontWeight.Bold) },
                        label = { Text("Совет") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Text("↗", fontWeight = FontWeight.Bold) },
                        label = { Text("Агент") }
                    )
                }
            }
        ) { contentPadding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    top = contentPadding.calculateTopPadding() + 18.dp,
                    end = 20.dp,
                    bottom = contentPadding.calculateBottomPadding() + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "AI COUNCIL  /  MULTI-AGENT WORKSPACE",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            when (selectedTab) {
                                1 -> "Совет экспертов"
                                2 -> "Агентный режим"
                                else -> "Ваш ИИ-штаб"
                            },
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            when (selectedTab) {
                                1 -> "Три независимых эксперта и отдельный координатор."
                                2 -> "Многошаговые задачи через инструменты с подтверждением действий."
                                else -> "Несколько точек зрения. Один проверяемый вывод."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item {
                    Card(
                        shape = RoundedCornerShape(28.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF173B3A), Color(0xFF1A2532), Color(0xFF292545))
                                    )
                                )
                                .padding(22.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(
                                    when (selectedTab) {
                                        1 -> "Сравнение, критика и синтез"
                                        2 -> "Инструменты под контролем"
                                        else -> "Аргументы важнее уверенного тона"
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    when (selectedTab) {
                                        1 -> "Быстрый ответ, независимый аудит, совет и глубокий анализ. Разногласия не скрываются усреднением."
                                        2 -> "Калькулятор, веб-поиск, чтение страниц и MCP. Чувствительные действия требуют явного разрешения."
                                        else -> "Настройте провайдеров, приложите материалы и выберите глубину анализа. История и проекты остаются на устройстве."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFDCE8E8)
                                )
                                Button(
                                    onClick = if (selectedTab == 2) onOpenAgent else onOpenCouncil,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF72E8CF),
                                        contentColor = Color(0xFF06231F)
                                    ),
                                    contentPadding = PaddingValues(vertical = 14.dp)
                                ) {
                                    Text(
                                        when (selectedTab) {
                                            2 -> "Открыть агента"
                                            1 -> "Открыть рабочее пространство"
                                            else -> "Перейти к задаче"
                                        },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Text(
                        "Состав совета",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                }
                item { FeatureCard("01  Основной эксперт", "Самостоятельно решает задачу и раскрывает ключевые допущения.", Color(0xFF72E8CF)) }
                item { FeatureCard("02  Независимый эксперт", "Проверяет результат другим способом и ищет альтернативные объяснения.", Color(0xFFB8A7FF)) }
                item { FeatureCard("03  Аудитор доказательств", "Ищет контрпримеры, слабые источники и данные, способные изменить вывод.", Color(0xFF8DB8FF)) }
                item { FeatureCard("04  Координатор", "Сопоставляет аргументы и формирует итог без ложного консенсуса.", Color(0xFFFFC27A)) }
                item {
                    Text("Работа с материалами", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("PDF · DOCX · XLSX · фото · голос", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Локальное извлечение текста и OCR. Перед отправкой материалов в облачные модели пользователь видит предварительный текст и подтверждает вставку.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "AI COUNCIL 4.2.0  ·  Проверяйте важные факты и источники",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureCard(title: String, description: String, accent: Color) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .background(accent.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 12.dp)
            ) {
                Text(title.take(2), color = accent, fontWeight = FontWeight.Bold)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title.drop(4), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
