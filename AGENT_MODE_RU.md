# Агентный режим AI Council (ветка `agent-mode`)

Этот PR **только добавляет** новые классы и не меняет существующие. Совет (`CouncilExecutionEngine`) продолжает работать как раньше; агент может вызвать его как инструмент `ask_council`.

## Новые классы (пакет `com.aicouncil.app`)

| Класс | Назначение |
|---|---|
| `Tool` | Контракт инструмента (имя, описание, JSON-схема, подтверждение, `execute`) |
| `ToolRegistry` | Реестр: встроенные инструменты и MCP в одном списке, формат OpenAI `tools` |
| `AgentChatClient` | Непотоковый клиент с `tools` / `tool_calls` (использует `EndpointPolicy`, `ProviderErrorFormatter`, `SecretRedactor`) |
| `AgentLoopEngine` | Цикл «модель → инструмент → результат → …», лимит шагов, подтверждения, защита от повторных вызовов |
| `BuiltinTools` | `calculate`, `web_search` (через `WebSearchService`), `ask_council` (через `CouncilBridge`) |
| `McpClient` | Клиент MCP по HTTP: подключает любой MCP-сервер и регистрирует его инструменты |

## Безопасность

- Результаты инструментов помечаются как **недоверенные данные** (защита от prompt injection) и проходят `SecretRedactor`.
- Инструменты, меняющие данные (все MCP-инструменты без `readOnlyHint=true`), выполняются только после `ConfirmationHandler.confirm(...)`.
- Лимиты: шаги (по умолчанию 8, максимум 20), размер результата инструмента (8000 символов).
- MCP: только HTTPS (HTTP — локальные адреса), токен задаётся вызывающим кодом в заголовках.
- В режиме «Local-only AI» внешние инструменты (`web_search`, MCP) регистрировать не следует.

## Подключение в `MainActivity` (пример)

```java
ToolRegistry registry = new ToolRegistry();
registry.register(BuiltinTools.calculator());
registry.register(BuiltinTools.webSearch(webSearchService, braveKey, tavilyKey));
registry.register(BuiltinTools.askCouncil((question, mode, cancel) -> runCouncilBlocking(question, mode)));

// Любой MCP-сервер (пример: GitHub; токен хранить в зашифрованных настройках)
Map<String, String> headers = new HashMap<>();
headers.put("Authorization", "Bearer " + githubToken);
McpClient github = new McpClient("github", "https://api.githubcopilot.com/mcp", headers);
for (Tool tool : github.connect(cancel)) registry.register(tool);   // в фоновом потоке

AgentLoopEngine.Config cfg = new AgentLoopEngine.Config();
cfg.endpoint = slot.endpoint; cfg.model = slot.model; cfg.apiKey = slot.apiKey;

AgentLoopEngine engine = new AgentLoopEngine(new AgentChatClient(), registry);
AgentLoopEngine.Result result = engine.run(cfg, userTask, cancel, listener, confirmationHandler);
```

`runCouncilBlocking` должен вызывать существующий конвейер совета в фоновом потоке и возвращать итоговый текст координатора.

## Ограничения этой версии

- Код не собирался и не запускался (нет Gradle в среде автора PR): нужен прогон CI `android-build.yml`.
- Требуется модель с поддержкой tool calling через OpenAI-совместимый API; многие локальные модели Ollama поддерживают его слабо.
- UI агента (экран, лента шагов, диалог подтверждения) и сохранение шагов в `LocalDataStore` — следующий шаг.
- Имена MCP-инструментов обрезаются до 64 символов; при коллизии последний зарегистрированный перекрывает предыдущий.
- Не добавлены Java smoke-тесты для `AgentLoopEngine` (рекомендуется мок `AgentChatClient`).
