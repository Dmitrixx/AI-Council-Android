# AI Council 4.4.1 — защищённый AgentOS API и реактивное состояние

## AgentOS 4.4.1

- Управляющие маршруты локального HTTP API требуют Bearer-токен, сгенерированный через SecureRandom и сохранённый в настройках рабочего пространства.
- Без токена доступны только `GET /health` и `OPTIONS`; API задач, агентов, состояния и мутаций защищено.
- Токен можно просмотреть командой `server token` и перевыпустить через `server rotate`. После ротации значение `AGENTOS_TOKEN` необходимо обновить у локальных клиентов.
- Экспортируемый Node.js proxy передаёт токен из переменной окружения, а не хранит секрет в исходнике.
- Общий AgentOS Store публикует события через SharedFlow, поэтому списки задач и запусков синхронизируются с API и движками без ручного обновления.

## Границы приложения

- Compose dashboard — единственная launcher-точка входа. Первый экран task-first: редактор задачи, пять режимов, импорт, веб-поиск, четыре роли и запуск.
- Compose передаёт `workspace_task`, `workspace_mode`, `workspace_web_search`, `workspace_auto_run` и `workspace_return_to_compose` в MainActivity.
- CouncilExecutionEngine остаётся единственным движком выполнения. Провайдеры, локальный режим, privacy confirmation, streaming, отмена и история продолжают работать в MainActivity.
- После выполнения MainActivity сохраняет полный результат и dialogue в Room history, пишет компактный снимок последнего результата, ждёт flush Room и возвращается в Compose.
- Compose показывает результат и раскрываемые карточки экспертов/координатора из `CouncilResultModel.parse(task, mode, result)`, без ручного угадывания ролей по тексту.
- В каждой карточке отображаются роль, статус, измеренная длительность этапа из четырёх slot timers, отметки неопределённости/споров/источников, текст ответа и признак обрезки.
- Кнопка подробного отчёта восстанавливает полный отчёт из Room и существующий `renderResultCards`; повторного вызова моделей нет.
- Кнопка «Продолжить диалог» открывает MainActivity с восстановленным report/dialogue, переводит фокус в существующее follow-up поле. Follow-up идёт через текущий провайдер, обновляет timer выбранного слота, сохраняет текущий dialogue, Room history и Compose snapshot.
- AgentActivity/MCP остаются отдельным функциональным разделом; импорт и OCR используют прежний picker и локальный pipeline.

## Общий контракт результатов

`CouncilResultModel` — структурированный, не зависящий от UI контракт:
- список независимых `ExpertResult` для трёх ролей;
- отдельный `coordinator`;
- status complete/error/partial/interrupted;
- text, error, truncation, duration и markers.
Compose и Views используют один parser. JVM-тесты закрепляют разделение трёх экспертов и координатора, а также сигналы неопределённости и частичного ответа.

## Снимок и долговременное хранение

Room — источник полного результата, истории, проектов и dialogue. SharedPreferences snapshot ограничен 60 000 символами и используется для быстрого возврата в главный экран. Подробный экран сопоставляет snapshot с Room по времени и задаче и предпочитает полный ответ. В snapshot не включаются API keys, provider URLs или tokens.

## Диалог и безопасность

- Новая Compose-кнопка продолжения не отправляет запрос сама по себе; она открывает старую подтверждённую форму уточнения.
- Пользователь выбирает эксперта, проверяет текст уточнения и нажимает существующую кнопку отправки.
- Локальный-only режим продолжает блокировать внешний поиск; provider secret storage не меняется.
- Агентные MCP tools продолжают требовать явного подтверждения.

## Пошаговая миграция UI

- Compose: workspace, последняя сводка результата, карточки трёх экспертов/координатора и переход в follow-up.
- Views: полный report/export/history/provider setup/OCR/резервные копии и legacy detailed report — пока совместимый функциональный слой.
- Следующий этап может переносить follow-up input/result editing и feedback в Compose после отдельной регрессионной приёмки.

## CI и проверки

JVM tests, static/architecture verification, desktop smoke, assembleDebug и Android UI instrumentation. Тесты проверяют структурированный parser, Compose role cards, статус/обрезку, Room full-result restore и переход к follow-up.
