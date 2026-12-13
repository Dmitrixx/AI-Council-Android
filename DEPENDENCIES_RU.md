# Зависимости AI Council 4.2.1

## Android build toolchain

- Android Gradle Plugin 9.4.0; Gradle 9.6.0; JDK 21 в CI.
- compileSdk 37.2 (Android 17 QPR2); minSdk 23; targetSdk 36.
- Java source/bytecode target 11, согласованный с Kotlin/Compose bytecode target 11.
- Compose Compiler Gradle Plugin 2.4.10, implementation dependency resolved from Maven Central.
- Jetpack Compose BOM 2026.09.00: stable Compose Foundation 1.12.1 and Material 3 1.4.0. The later Material 3 1.5.0 ripple artifact requires API 24, so it is deliberately not selected while API 23 support is retained.
- AndroidX Activity Compose 1.13.0.
- Room 2.8.5; LocalDataStore opens the previous SQLite file and local_payload table, preserving column names and JSON payloads.
- OkHttp 4.12.0, PDFBox-Android 2.0.27.0, ML Kit Text Recognition 16.0.1, Tesseract4Android 4.9.0, ExifInterface 1.4.2.

## Совместимость приложения

- Минимальная версия остаётся Android 6.0 (API 23).
- Повышение bytecode target до Java 11 нужно для совместимости с Compose libraries. Это compile-time target, а не повышение minSdk или targetSdk.
- Java-код основного приложения не требует Java 11 runtime API; Android D8/R8 преобразует байткод под поддерживаемые Android API.
- Локальные OCR-модели остаются отдельными скачиваемыми данными; веса LLM в APK не добавлены.


## Главный экран 4.2.1

- Главная точка входа — Compose + Material 3 task-first workspace; Compose BOM остаётся 2026.09.00, Material 3 1.4.0, чтобы не терять Android API 23.
- Compose передаёт `workspace_task`, `workspace_mode`, `workspace_web_search` и `workspace_auto_run` существующей MainActivity. Импорт использует старый OCR pipeline, история и настройки — старые функциональные разделы.
- UI hand-off и видимость основных контролов проверяются Android instrumentation tests.
