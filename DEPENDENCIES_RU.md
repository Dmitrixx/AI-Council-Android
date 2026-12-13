# Зависимости AI Council 4.3.0

## Android build toolchain

- Android Gradle Plugin 9.4.0; Gradle 9.6.0; JDK 21 в CI.
- compileSdk 37.2 (Android 17 QPR2); minSdk 23; targetSdk 36.
- Java/Kotlin bytecode target 11.
- Compose Compiler Gradle Plugin 2.4.10.
- Jetpack Compose BOM 2026.09.00 / Material 3 1.4.0 (API 23 совместимость).
- AndroidX Activity Compose 1.13.0.
- Room 2.8.5; прежний SQLite-файл и таблица local_payload сохранены.
- OkHttp 4.12.0, PDFBox-Android 2.0.27.0, ML Kit Text Recognition 16.0.1, Tesseract4Android 4.9.0, ExifInterface 1.4.2.

## Результатный слой Compose 4.3.0

- Новый Compose latest-result card не требует дополнительных библиотек.
- Последний результат хранится в ограниченном SharedPreferences snapshot для мгновенного восстановления; полная история и dialogue остаются в Room.
- Подробные карточки экспертов и координатора по-прежнему формируются из CouncilResultModel в старом UI.
- Снимок не включает URL/API ключи и другие настройки провайдеров.
- Instrumentation проверяет Compose result preview и восстановление Views result cards.

## Совместимость приложения

- minSdk 23 (Android 6.0), targetSdk 36.
- Локальные OCR-модели остаются отдельными скачиваемыми данными; веса LLM в APK не добавлены.
