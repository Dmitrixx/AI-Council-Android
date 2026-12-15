#!/usr/bin/env python3
"""Verify tracked Android accessibility and instrumentation sources without changing them."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".")

BUILD = ROOT / "app/build.gradle"
ACTIVITY = ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java"
TEST = ROOT / "app/src/androidTest/java/com/aicouncil/app/NavigationAndCancellationSmokeTest.java"

def require(source: str, markers: tuple[str, ...], label: str) -> None:
    missing = [marker for marker in markers if marker not in source]
    if missing:
        raise SystemExit(label + " is missing required markers: " + repr(missing))

def main() -> int:
    for path in (BUILD, ACTIVITY, TEST):
        if not path.is_file():
            raise SystemExit("Required tracked Android UI test source is missing: " + str(path))

    build = BUILD.read_text(encoding="utf-8")
    activity = ACTIVITY.read_text(encoding="utf-8")
    test = TEST.read_text(encoding="utf-8")

    require(build, (
        "testInstrumentationRunner 'androidx.test.runner.AndroidJUnitRunner'",
        "androidTestImplementation 'androidx.test.espresso:espresso-core:3.6.1'",
    ), "app/build.gradle")

    require(activity, (
        "status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE)",
        'taskProgress.setContentDescription("Прогресс выполнения задачи")',
        'item.setContentDescription((selected ? "Выбран раздел: " : "Открыть раздел: ") + navTitles[ni])',
        'navItems[j].setContentDescription((active ? "Выбран раздел: " : "Открыть раздел: ") + navTitles[j])',
    ), "MainActivity.java")

    require(test, (
        "public void stopButtonSignalsUserCancellationAndDisablesRepeatTap()",
        "Stop button click listener must run",
        "Cancellation flag must be set",
        "Stop button must disable repeat taps",
    ), "NavigationAndCancellationSmokeTest.java")

    print("Tracked Android UI accessibility markers and cancellation instrumentation source verified; no files changed.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
