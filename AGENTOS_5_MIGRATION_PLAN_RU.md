# AgentOS 5.0 — план миграции и реализации

Статус: план, основанный на утверждённом направлении AgentOS-only.
Исходная точка: commit 9b392747e7b1f45c4d5bb432ad9c13aaba897200.
Рабочая ветка: agentos/5.0-foundation.
Не менять main; не объединять PR без отдельного явного решения.

## Текущее состояние реализации

По состоянию на текущую ветку:
- Этап 1 (AgentOS-only shell): код переключения LAUNCHER на AgentOS Workspace и старт на Home добавлен. Старый ComposeDashboard закрыт от внешнего запуска, но не удалён.
- Этап 2 (Provider Catalog): добавлен read-only каталог существующих четырёх слотов и совместимое чтение двух форматов секретов. Автоматическое преобразование/очистка исходных настроек ещё не выполняется.
- Этап 3 (durable Runtime): добавлены RunStateMachine и отдельная Room-схема Run/RunStep/RuntimeEvent с транзакционными переходами и idempotency. Эти классы пока не подключены к UI Task Queue, реальному AgentLoopEngine и WorkManager.
- Instrumentation tests для launcher и Room Runtime добавлены; их выполнение на Android-эмуляторе или реальном устройстве — отдельный quality gate.
- Остальные этапы (WorkManager recovery, реальное выполнение инструментов через Runtime, субагенты, исполняемые Workflow, Memory/RAG, A2A) остаются будущей работой.

Это описание отражает фактическое состояние кода, а не обещание завершённых функций.

## Правила миграции

- Не удалять старый модуль до того, как его данные и нужные функции перенесены, а новая реализация покрыта тестами.
- Не менять package/applicationId или release signing key.
- Не сбрасывать SharedPreferences, Room, Android Keystore или пользовательские файлы.
- Сначала обеспечить резервный экспорт и идемпотентную миграцию; затем переключить launcher; только после этого убрать старые маршруты.
- Каждый этап должен собираться и иметь независимый критерий приёмки.
- Debug APK не собирать; выпускать только подписанный Release APK после проверок.
- Не считать успешную сборку доказательством работающего background runtime — нужны runtime/instrumentation тесты.

## Этап 0 — архитектурная фиксация и базовая линия

- Зафиксировать AgentOS 5.0 architecture specification.
- Зафиксировать список старых хранилищ, форматов секретов, маршрутов и legacy engines.
- Снять baseline тестов/CI и текущую подпись.
- Создать отдельную ветку от последнего проверенного commit PR #9.

Критерии:
- PR #9 остаётся draft/unmerged.
- main без изменений.
- базовая сборка и тесты воспроизводимы.
- документ миграции содержит точные ключи и владельцев данных.

## Этап 1 — AgentOS-only shell

- Переключить единственный LAUNCHER activity на AgentOSWorkspaceActivity.
- Открывать AgentOS по умолчанию на Home/Dashboard, не на фиктивном Pipeline.
- Скрыть старые AI Council навигационные маршруты из стартового сценария.
- Временно сохранить legacy Activities как внутренние маршруты Runtime, чтобы не сломать уже переносимые функции.
- Обновить архитектурные проверки и instrumentation tests под единый launcher.

Критерии:
- после установки и запуска открывается AgentOS без промежуточного/старого экрана;
- Back/rotation/process recreation не открывают старый dashboard;
- Task/Agent/Integrations доступны из одного shell;
- никакие настройки и данные не меняются.

## Этап 2 — единый Provider Catalog и SecretStore

- Инвентаризировать settings и agent_prefs.
- Создать ProviderRepository и SecretStore с Android Keystore.
- Читать четыре существующих provider slots без изменения шифротекста.
- Добавить migration marker и отчёт о количестве найденных/перенесённых настроек (без значений секретов).
- Перевести Agent Runtime с независимых endpoint/model/key полей на Provider ID.
- Создать единый экран выбора модели и проверки capabilities.

Критерии:
- все существующие четыре provider slots видны;
- старые API keys расшифровываются только прежним совместимым механизмом;
- новый Store сохраняет секреты зашифрованными;
- значения ключей не попадают в logs, console, backup plaintext или crash messages;
- повторный запуск миграции не создаёт дубликаты и не теряет настройки.

## Этап 3 — долговечное состояние и Agent Runtime

- Ввести Room Entities/DAOs для Task, Run, RunStep, AgentDefinition, ApprovalRequest, Artifact, RuntimeEvent.
- Ввести централизованную state machine.
- Вынести исполнение из AgentActivity в AgentRuntime + TaskOrchestrator.
- Добавить WorkManager для отложенного/возобновляемого выполнения и foreground UX для продолжительных пользовательских задач.
- Сделать checkpoints, idempotency keys, bounded retries, cancellation и recovery.
- Перенести существующий AgentLoopEngine в core runtime, оставить его UI-независимым.

Критерии:
- ручной запуск, пауза, продолжение, отмена и повтор работают;
- process death не создаёт дубликатов tool-calls;
- завершённые шаги не запускаются повторно;
- ошибки и ограничения Android видны пользователю;
- экран можно закрыть, состояние Run не теряется.

## Этап 4 — полноценная система инструментов

- Ввести Tool Catalog, ToolInvoker и ToolPolicy.
- Перенести calculator, web_search, read_url, PDF/OCR, file tools, MCP и webhooks в отдельные адаптеры.
- Ввести read/write/external-send/destructive capabilities.
- Уточнить обязательность approval и политику идемпотентности.
- Ограничить hosts, размеры запросов/ответов, timeout, retries and rate limits.
- Добавить prompt-injection regression suite.

Критерии:
- агент видит только инструменты, разрешённые для его роли и Run;
- внешнее отправление/изменение данных нельзя выполнить без заданного подтверждения;
- MCP инструменты всегда имеют source/provenance и ограниченные права;
- выводы файлов/страниц/инструментов маркируются как недоверенные данные.

## Этап 5 — настоящая мультиагентность

- Превратить AgentProfile в AgentDefinition.
- Создать родительский/дочерний Run и AgentSession.
- Реализовать Coordinator, Researcher, Analyst, Builder, Reviewer.
- Добавить bounded parallelism, общий budget/deadline, event aggregation and delegation.
- Перенести CouncilExecutionEngine в инструмент MultiAgentReview, затем удалить старую UI-навигацию и старые flow-specific зависимости.

Критерии:
- тест подтверждает, что два независимых агента могут исполняться параллельно в пределах лимита;
- каждый агент имеет отдельный trace, tool permissions и бюджет;
- Coordinator использует реальные выходы агентов, а не синтезированные заглушки;
- отмена родительской задачи отменяет дочерние задачи.

## Этап 6 — настоящий Workflow Engine

- Описать версионируемую JSON-схему workflow.
- Реализовать типизированные node/edge contracts.
- Реализовать validator и scheduler для Trigger, Agent, Tool, Condition, Parallel, Join, Approval, Retry, Wait, Output.
- Реализовать snapshots и run details.
- Заменить текущий декоративный Pipeline Canvas реальным редактором и исполнителем.

Критерии:
- простая цепочка, ветвление, parallel/join, approval, retry and recovery проходят тесты;
- циклы без явного лимита запрещены;
- редактирование не меняет уже запущенный snapshot;
- UI честно отображает реальное состояние каждого узла.

## Этап 7 — Memory / RAG

- Разделить working, episodic, project and semantic memory.
- Добавить источники, provenance, retention, consent and delete.
- Исключить секреты и запрещённые данные из индекса.
- Начать с локального полнотекстового/метаданного поиска; embeddings/RAG добавлять за интерфейсом, чтобы провайдер и локальный индекс были сменными.

Критерии:
- retrieval всегда возвращает источник;
- память включается по согласию и удаляется по запросу;
- нет смешивания памяти разных проектов/пользователей;
- prompt injection в индексированном документе не меняет правила агента.

## Этап 8 — MCP/A2A, Android actions and automation

- Актуализировать MCP compatibility layer и тесты на старые/новые ревизии.
- Добавить A2A как отдельную интеграцию внешних агентов.
- Добавить Android Share/SAF/notifications и ограниченные event triggers.
- Добавить расписания только после проверки Android background constraints.

Критерии:
- protocol adapters не обходят ToolPolicy;
- все внешние вызовы журналируются;
- таймеры/триггеры не выдаются за гарантированно точные при Doze/quota restrictions;
- внешние агенты работают с ограниченными scopes и бюджетами.

## Этап 9 — удаление legacy UI и кода

Удалять только после завершения миграционных критериев:
- ComposeDashboardActivity как отдельный старый launcher/dashboard.
- Старый MainActivity UI и legacy Council-specific screen routes.
- AgentActivity UI после переноса UX в Compose.
- Дублирующиеся провайдерные настройки из agent_prefs после подтверждённого переноса.
- Старые SharedPreferences data only после успешной миграции и периода совместимости.

Не удалять по названию: OCR, document extraction, web clients, policies, multi-expert reasoning, encryption и export могут остаться внутренними инструментами/сервисами.

Критерии:
- поиск ссылок/manifest/navigation/tests подтверждает отсутствие неиспользуемых legacy entry points;
- все полезные функции доступны через AgentOS Tool Catalog;
- migration test проходит с реальной копией старого состояния;
- backup/restore совместим с предыдущей версией.

## Этап 10 — выпуск и эксплуатационная готовность

- JVM, architecture, static, migration, security and workflow tests.
- Android instrumentation on emulator/device for lifecycle, permissions, keyboard, large fonts and background recovery.
- Signed release APK; SHA-256; сохранённый source snapshot.
- Install-over-existing test: подпись совпадает, данные и API keys сохранены.
- Rollback instructions and release notes.
- Только после этого — закрытие legacy PR/веток по отдельному решению.

## Первая реализационная задача

Начать с этапа 1: AgentOS становится LAUNCHER, стартует на Dashboard/Home, а старые экраны остаются внутренними до переноса всех функций. Это небольшой, проверяемый vertical slice, который закрепит новую продуктовую оболочку, не ставя под угрозу сохранность данных.
