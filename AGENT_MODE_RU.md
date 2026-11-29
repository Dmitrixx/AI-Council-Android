# Агентный режим AI Council

Агент решает задачу в цикле: модель вызывает инструменты, получает результаты и повторяет, пока не даст финальный ответ.
Совет (`CouncilExecutionEngine`) не тронут и работает как раньше.

## Классы (пакет `com.aicouncil.app`)

| Класс | Назначение |
|---|---|
| `Tool`, `ToolRegistry` | Контракт и реестр инструментов (формат OpenAI `tools`) |
| `AgentChatClient` | Клиент с `tools` / `tool_calls`, без стрима; повтор при 429 и 5xx |
| `AgentLoopEngine` | Цикл агента: лимит шагов, подтверждения, защита от повторных вызовов, отмена |
| `BuiltinTools` | `calculate`, `web_search`, `ask_council` (через `CouncilBridge`) |
| `McpClient` | Подключение MCP-серверов по HTTP (JSON и SSE) |
| `AgentActivity` | Экран «Агент» — вторая иконка запуска «AI Council Агент» |

## Как пользоваться

1. Откройте приложение «AI Council Агент» (отдельная иконка).
2. Укажите адрес API (OpenAI-совместимый), модель и ключ. Модель должна поддерживать tool calling.
3. По желанию добавьте ключи Brave/Tavily для веб-поиска и подключите MCP-сервер (адрес + токен).
4. Опишите задачу и нажмите «Запустить». Шаги видны в ленте, «Стоп» прерывает работу.
5. Действия, меняющие данные (все MCP-инструменты без `readOnlyHint=true`), выполняются только после вашего подтверждения.

## Безопасность

- Результаты инструментов помечаются как недоверенные данные (защита от prompt injection) и проходят `SecretRedactor`.
- Лимиты: шаги (по умолчанию 8, максимум 20), размер результата инструмента (8000 символов).
- MCP и API облака: только HTTPS; HTTP разрешён для локальных адресов (`EndpointPolicy`).
- Секреты по умолчанию только в памяти. Если включено «Запомнить», они шифруются Android Keystore (`CouncilCrypto`); при сбое шифрования не сохраняются вообще.

## Подключение в свой код (пример)

```java
ToolRegistry registry = new ToolRegistry();
registry.register(BuiltinTools.calculator());
registry.register(BuiltinTools.askCouncil((question, mode, cancel) -> runCouncilBlocking(question, mode)));

AgentLoopEngine engine = new AgentLoopEngine(new AgentChatClient(), registry);
AgentLoopEngine.Result result = engine.run(cfg, userTask, cancel, listener, confirmationHandler);
```

`runCouncilBlocking` должен запускать существующий конвейер совета в фоновом потоке и возвращать текст координатора.

## Тесты

JVM-тесты в `app/src/test` (клиент, цикл, MCP, калькулятор) ходят на локальный HTTP-сервер, внешняя сеть не нужна:

```
./gradlew testDebugUnitTest
```

Новые классы исключены из офлайн-компиляции `tools/desktop_smoke/run.sh` (там только заглушки org.json/OkHttp/Android).

Чтобы тесты запускались в CI, добавьте в `.github/workflows/android-build.yml` перед шагом «Build debug APK»:

```yaml
      - name: JVM unit tests (agent mode)
        continue-on-error: true   # убрать, когда шаг станет зелёным
        working-directory: ${{ steps.source.outputs.project_dir }}
        run: gradle --no-daemon --stacktrace testDebugUnitTest
```

## Что осталось

- `ask_council` и общие зашифрованные слоты провайдеров требуют правки `MainActivity` (кнопка запуска агента и мост к конвейеру совета).
- Сохранение истории шагов агента в `LocalDataStore`.
- Нужна проверка на реальной модели: цикл пока проверен только тестами с имитацией сервера.
