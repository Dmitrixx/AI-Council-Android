# Зависимости AI Council 4.4.0

## Android build toolchain

- Android Gradle Plugin 9.4.0; Gradle 9.6.0; JDK 21 в CI.
- compileSdk 37.2 (Android 17 QPR2); minSdk 23; targetSdk 36.
- Java/Kotlin bytecode target 11.
- Compose Compiler Gradle Plugin 2.4.10.
- Jetpack Compose BOM 2026.09.00 / Material 3 1.4.0 (API 23 совместимость).
- AndroidX Activity Compose 1.13.0.
- Room 2.8.5; прежний SQLite-файл и local_payload сохранены.
- OkHttp 4.12.0, PDFBox-Android 2.0.27.0, ML Kit 16.0.1, Tesseract4Android 4.9.0, ExifInterface 1.4.2.

## Structured result and conversation UI

- CouncilResultModel is a pure Java structured parser and remains shared by Compose and Views.
- Compose result cards add no external dependencies; they render expert/coordinator sections, status, time and markers.
- Follow-up reuses the existing Activity and provider client; no second chat transport or new provider credentials are added.
- Tests cover the structured parser, role composition and legacy follow-up handoff.

## Compatibility

- minSdk 23 (Android 6.0), targetSdk 36.
- OCR models remain separately downloaded assets; no LLM weights are bundled in APK.
