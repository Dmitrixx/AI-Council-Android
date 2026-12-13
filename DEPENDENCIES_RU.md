# Зависимости AI Council 4.2.2

## Android build toolchain

- Android Gradle Plugin 9.4.0; Gradle 9.6.0; JDK 21 в CI.
- compileSdk 37.2 (Android 17 QPR2); minSdk 23; targetSdk 36.
- Java source/bytecode target 11, согласованный с Kotlin/Compose bytecode target 11.
- Compose Compiler Gradle Plugin 2.4.10, implementation dependency resolved from Maven Central.
- Jetpack Compose BOM 2026.09.00: stable Compose Foundation 1.12.1 and Material 3 1.4.0, retaining API 23 support.
- AndroidX Activity Compose 1.13.0.
- Room 2.8.5; LocalDataStore opens the previous SQLite file and local_payload table, preserving column names and JSON payloads.
- OkHttp 4.12.0, PDFBox-Android 2.0.27.0, ML Kit Text Recognition 16.0.1, Tesseract4Android 4.9.0, ExifInterface 1.4.2.

## Совместимость приложения

- Минимальная версия остаётся Android 6.0 (API 23).
- Повышение bytecode target до Java 11 нужно для совместимости с Compose libraries. Это compile-time target, а не повышение minSdk или targetSdk.
- Java-код основного приложения не требует Java 11 runtime API; Android D8/R8 преобразует байткод под поддерживаемые Android API.
- Локальные OCR-модели остаются отдельными скачиваемыми данными; веса LLM в APK не добавлены.

## Состояние главного экрана 4.2.2

- Compose и MainActivity используют общий preference-контракт для draftPrompt, draftMode/mode и webSearchEnabled; MainActivity сохраняет совместимый Room payload.
- Локальный режим принудительно отключает веб-поиск; API-ключи и provider secrets не добавлены в новое состояние экрана.
- Theme selection использует прежний appTheme preference.
- Instrumentation tests проверяют восстановление состояния, сохранение изменений и privacy lock.
