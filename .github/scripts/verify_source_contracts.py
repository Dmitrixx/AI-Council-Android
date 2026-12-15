#!/usr/bin/env python3
"""Validate compiler-compatibility fallbacks, mode descriptions and app version metadata."""
from pathlib import Path
import re
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
ACTIVITY = ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java"
CHAT = ROOT / "app/src/main/java/com/aicouncil/app/ChatCompletionsClient.java"
GRADLE = ROOT / "app/build.gradle"

def main() -> int:
    for path in (ACTIVITY, CHAT, GRADLE):
        if not path.is_file():
            raise SystemExit("Required source-contract file is missing: " + str(path))
    activity = ACTIVITY.read_text(encoding="utf-8")
    chat = CHAT.read_text(encoding="utf-8")
    gradle = GRADLE.read_text(encoding="utf-8")

    gradle_version = re.search(r"versionName\\s+'([^']+)'", gradle)
    app_version = re.search(r'APP_VERSION\\s*=\\s*"([^"]+)"', activity)
    if not gradle_version or not app_version or gradle_version.group(1) != app_version.group(1):
        raise SystemExit("MainActivity APP_VERSION must match app/build.gradle versionName")

    chat_markers = (
        "max_completion_tokens",
        "catch (Exception invalidFallbackJson)",
        "не удалось подготовить совместимый лимит токенов",
    )
    missing = [marker for marker in chat_markers if marker not in chat]
    if missing:
        raise SystemExit("ChatCompletionsClient compatibility fallback is incomplete: " + repr(missing))

    if "String[] modeDescriptions=" not in activity or "TextView modeDescription=text(modeDescriptions[selectedMode]" not in activity:
        raise SystemExit("MainActivity mode descriptions are not tracked as a selected-mode mapping")

    print("Tracked Java compatibility fallback and version metadata verified: " + gradle_version.group(1))
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
