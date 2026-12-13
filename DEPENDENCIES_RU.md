# Зависимости AI Council 4.2.0

## Android build toolchain

- Android Gradle Plugin 9.4.0; Gradle 9.6.0; JDK 21 в CI.
- compileSdk 37.2 (Android 17 QPR2); minSdk 23; targetSdk 36.
- Java source/bytecode target 11, согласованный с Kotlin/Compose bytecode target 11.
- Compose Compiler Gradle Plugin 2.4.10, implementation dependency resolved from Maven Central.
- Jetpack Compose BOM 2026.12.00; Material 3.
- AndroidX Activity Compose 1.13.0.
- Room 2.8.5; LocalDataStore открывает прежний файл SQLite и таблицу local_payload, сохраняя имена колонок и JSON payload.
- OkHttp 4.12.0, PDFBox-Android 2.0.27.0, ML Kit Text Recognition 16.0.1, Tesseract4Android 4.9.0, ExifInterface 1.4.2.

## Совместимость приложения

- Минимальная версия остаётся Android 6.0 (API 23).
- Повышение bytecode target до Java 11 нужно для совместимости с Compose libraries. Это compile-time target, а не повышение minSdk или targetSdk.
- Java-код основного приложения не требует Java 11 runtime API; Android D8/R8 преобразует байткод под поддерживаемые Android API.
- Локальные OCR-модели остаются отдельными скачиваемыми данными; веса LLM в APK не добавлены.
