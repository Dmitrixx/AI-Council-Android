#!/usr/bin/env python3
"""Validate tracked verification/documentation markers; never rewrite source during CI."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
ACTIVITY = ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java"
README = ROOT / "README_RU.md"

MAIN_REQUIRED = (
    "Параметры изменены · нужна перепроверка",
    "testedFingerprint.equals(providerConfigFingerprint(index))",
    "Проверка прервана · запустите снова",
    "512,1024,2048,4096,8192,16384",
    'detail.setText(buffer.length() == 0 ? "Ожидает потокового ответа…" : buffer.toString())',
    "buffer.length() < 180000",
    "Частичный результат сохранён",
    "Остановлено пользователем. Частичный результат сохранён.",
    "не является доказательством",
    "MAX_DOCUMENT_IMPORT_BYTES = 10 * 1024 * 1024",
    "MAX_TEXT_IMPORT_BYTES = 256 * 1024",
    "Импорт документа уже выполняется",
    "блокирует облачный follow-up",
)

README_REQUIRED = (
    "не включаются",
    "предпросмотр",
    "редакт",
    "сканированных PDF",
    "первых пяти страниц",
    "не встроены веса языковой модели и on-device inference runtime",
    "Ollama/LM Studio",
    "HTTP в LAN не шифрует трафик",
    "поисковым сервисам",
    "не выключает веб-поиск",
    "поисковая фраза отправляется внешним поисковым сервисам",
)

FORBIDDEN = ("PERSONAL AI WORKSPACE", "Color.rgb(111, 245, 211)")

def main() -> int:
    if not ACTIVITY.is_file() or not README.is_file():
        raise SystemExit("Required tracked source/documentation file is missing")
    source = ACTIVITY.read_text(encoding="utf-8")
    readme = README.read_text(encoding="utf-8")
    missing_main = [item for item in MAIN_REQUIRED if item not in source]
    missing_readme = [item for item in README_REQUIRED if item not in readme]
    forbidden = [item for item in FORBIDDEN if item in source]
    if missing_main or missing_readme or forbidden:
        raise SystemExit(
            "Tracked verification markers are incomplete; "
            + "MainActivity=" + repr(missing_main)
            + "; README=" + repr(missing_readme)
            + "; forbidden=" + repr(forbidden)
        )
    print("Tracked MainActivity markers and privacy/import documentation verified; no files changed.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
