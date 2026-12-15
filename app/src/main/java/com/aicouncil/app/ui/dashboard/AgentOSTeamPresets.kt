package com.aicouncil.app.ui.dashboard

/**
 * A demo team is a prompt-level role assignment for the existing multi-expert Council route.
 * It deliberately does not create or mutate persistent AgentLoopEngine profiles.
 */
internal data class AgentOSTeamRole(
    val providerSlot: Int,
    val title: String,
    val responsibility: String
)

internal data class AgentOSTeamPreset(
    val id: String,
    val name: String,
    val description: String,
    val roles: List<AgentOSTeamRole>,
    val sampleTask: String,
    val webSearch: Boolean,
    val mode: Int = 3
 ) {
    /** Maximum requests in Deep Analysis: 3 independent answers + 3 critiques + synthesis. */
    val maxModelCalls: Int get() = if (mode == AgentOSTeamPresets.DEEP_ANALYSIS_MODE) 7 else 1

    fun buildRoleOverride(providerSlot: Int): String {
        val role = roles.firstOrNull { it.providerSlot == providerSlot }
            ?: throw IllegalArgumentException("Unknown provider slot: $providerSlot")
        return buildString {
            appendLine("ВРЕМЕННАЯ РОЛЬ ДЛЯ ЭТОГО ЗАПУСКА AGENTOS")
            appendLine("Слот: ИИ №$providerSlot")
            appendLine("Название роли: ${role.title}")
            appendLine("Обязанности: ${role.responsibility}")
            if (providerSlot == 4) {
                appendLine("Ты координатор: дождись и сопоставь результаты трёх экспертных слотов, не выдавай их работу за собственную проверку.")
                appendLine("Отдели согласованные факты от разногласий и явно перечисли нерешённые вопросы.")
            } else {
                appendLine("Работай независимо в рамках своей специализации и не имитируй ответы других слотов.")
                appendLine("Подготовь конкретные выводы, основания, ограничения и вопросы для перекрёстной проверки.")
            }
        }.trim()
    }

    fun buildPrompt(userTask: String): String {
        val cleanTask = userTask.trim()
        require(cleanTask.isNotEmpty()) { "Задача команды не может быть пустой" }
        require(roles.size == 4 && roles.map { it.providerSlot }.toSet() == setOf(1, 2, 3, 4)) {
            "Комбинация должна назначать роли всем четырём слотам Совета ИИ"
        }

        return buildString {
            appendLine("ТЕСТОВАЯ КОМАНДА AGENTOS: $name")
            appendLine(description)
            appendLine()
            appendLine("РАСПРЕДЕЛЕНИЕ РОЛЕЙ ПО СЛОТАМ")
            roles.sortedBy { it.providerSlot }.forEach { role ->
                appendLine("ИИ №${role.providerSlot} — ${role.title}: ${role.responsibility}")
            }
            appendLine()
            appendLine("ПОРЯДОК РАБОТЫ")
            appendLine("1. ИИ №1, ИИ №2 и ИИ №3 сначала анализируют задачу независимо, каждый со своей назначенной ролью.")
            appendLine("2. Эксперты сравнивают выводы, находят противоречия, пробелы и слабые допущения; не подгоняют ответы друг под друга.")
            appendLine("3. ИИ №3 отдельно проверяет доказательства, расчёты, ограничения и неподтверждённые утверждения.")
            appendLine("4. ИИ №4 — координатор: сопоставляет экспертные ответы, отделяет согласованные факты от разногласий и формирует единый итог.")
            appendLine()
            appendLine("ПРАВИЛА")
            appendLine("- Не выдумывай источники, результаты тестов, цены, логи или отсутствующие исходные данные.")
            appendLine("- Явно показывай допущения, неопределённость и то, что нужно уточнить.")
            appendLine("- Если эксперты не согласны, сохрани суть разногласия и объясни, что изменит вывод.")
            appendLine("- Не выполняй необратимые действия и не раскрывай секреты.")
            appendLine()
            appendLine("ФОРМАТ ИТОГА")
            appendLine("1. Краткий вывод координатора.")
            appendLine("2. Вклад каждого эксперта.")
            appendLine("3. Что удалось подтвердить и что осталось спорным.")
            appendLine("4. Практические следующие шаги и недостающие данные.")
            appendLine()
            appendLine("ЗАДАЧА ПОЛЬЗОВАТЕЛЯ")
            appendLine(cleanTask)
        }
    }
}

internal object AgentOSTeamPresets {
    const val DEEP_ANALYSIS_MODE = 3

    val all: List<AgentOSTeamPreset> = listOf(
        AgentOSTeamPreset(
            id = "research_review",
            name = "Исследование и проверка",
            description = "Подходит для поиска вариантов, сопоставления характеристик и проверки фактов.",
            roles = listOf(
                AgentOSTeamRole(1, "Исследователь", "Собирает исходные факты и варианты, отмечает дату и происхождение данных."),
                AgentOSTeamRole(2, "Профильный аналитик", "Сравнивает характеристики, условия, цифры и практические ограничения."),
                AgentOSTeamRole(3, "Аудитор источников", "Ищет неподтверждённые заявления, противоречия и пробелы в доказательствах."),
                AgentOSTeamRole(4, "Координатор", "Сводит результаты, показывает уверенность и формирует итоговую таблицу.")
            ),
            sampleTask = "Сравните два подхода к резервному питанию домашнего роутера: компактный готовый ИБП и сборка на LiFePO4. Оцените безопасность, ресурс, стоимость и обслуживание. Укажите, какие исходные данные нужно уточнить.",
            webSearch = true
        ),
        AgentOSTeamPreset(
            id = "android_build",
            name = "Разработка Android-функции",
            description = "Команда для проектирования функции, проверки реализации и подготовки тестов.",
            roles = listOf(
                AgentOSTeamRole(1, "Android-архитектор", "Определяет требования, границы компонентов, жизненный цикл и совместимость."),
                AgentOSTeamRole(2, "Инженер реализации", "Предлагает конкретную реализацию, интеграцию с текущей архитектурой и обработку ошибок."),
                AgentOSTeamRole(3, "QA и аудитор безопасности", "Проверяет крайние случаи, хранение данных, разрешения, регрессии и тест-кейсы."),
                AgentOSTeamRole(4, "Технический координатор", "Собирает согласованный план, критерии приёмки и список файлов для изменения.")
            ),
            sampleTask = "В Android-приложении нужно добавить надёжное сохранение черновика формы. Предложите архитектуру, поведение при повороте экрана и восстановлении процесса, требования к приватности и тест-кейсы.",
            webSearch = false
        ),
        AgentOSTeamPreset(
            id = "incident_diagnostics",
            name = "Диагностика сбоя",
            description = "Разделяет симптомы, гипотезы, проверку причин и безопасный порядок диагностики.",
            roles = listOf(
                AgentOSTeamRole(1, "Аналитик симптомов", "Строит картину ожидаемого и фактического поведения, перечисляет недостающие наблюдения."),
                AgentOSTeamRole(2, "Исследователь причин", "Формирует ранжированные гипотезы и предлагает проверки, которые различают причины."),
                AgentOSTeamRole(3, "Независимый критик", "Проверяет альтернативные объяснения, ищет логические скачки и рискованные действия."),
                AgentOSTeamRole(4, "Координатор диагностики", "Формирует пошаговый план от безопасных проверок к более глубоким.")
            ),
            sampleTask = "Учебный сценарий: после обновления Android-приложение иногда закрывается при открытии экрана настроек. Составьте план диагностики. Не утверждайте причину без логов и предложите, какие данные собрать в первую очередь.",
            webSearch = false
        ),
        AgentOSTeamPreset(
            id = "decision_matrix",
            name = "Сравнение и выбор решения",
            description = "Помогает сравнить несколько вариантов без поспешного выбора и скрытых допущений.",
            roles = listOf(
                AgentOSTeamRole(1, "Эксперт по вариантам", "Выявляет реальные альтернативы и критерии, важные для исходной задачи."),
                AgentOSTeamRole(2, "Аналитик затрат и пользы", "Сопоставляет стоимость владения, выгоды, ограничения и компромиссы."),
                AgentOSTeamRole(3, "Критик рисков", "Проверяет слабые стороны каждого варианта, скрытые расходы и сценарии отказа."),
                AgentOSTeamRole(4, "Координатор решения", "Строит матрицу сравнения и объясняет, при каких условиях меняется вывод.")
            ),
            sampleTask = "Сравните три варианта хранения служебных логов в Android-приложении: SharedPreferences, Room и отдельные файлы. Учтите объём, поиск, миграции, приватность, резервное копирование и сложность сопровождения.",
            webSearch = false
        )
    )
}
