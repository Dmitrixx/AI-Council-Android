#!/usr/bin/env python3
"""Verify the architecture migration, tracked sources, and offline-safe build wiring."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
errors = []

def check(label, condition):
    if condition:
        print("PASS:", label)
    else:
        errors.append(label)
        print("FAIL:", label)

gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
activity = ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java"
store = (ROOT / "app/src/main/java/com/aicouncil/app/LocalDataStore.java").read_text(encoding="utf-8")
workflow = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
restore = (ROOT / ".github/scripts/apply_mainactivity_extract_all.py").read_text(encoding="utf-8")
executor_script = (ROOT / ".github/scripts/apply_runtime_architecture.py").read_text(encoding="utf-8")

check("complete MainActivity is checked into the repository", activity.is_file() and activity.stat().st_size > 100000)
check("compileSdk 37 and Kotlin Compose are enabled", "compileSdk 37" in gradle and "enableKotlin = true" in gradle and "compose true" in gradle)
check("Material 3 and current Compose BOM are enabled", "androidx.compose.material3:material3" in gradle and "compose-bom:2026.12.00" in gradle)
check("Room runtime and Java annotation processor are present", "room-runtime:2.8.5" in gradle and "room-compiler:2.8.5" in gradle)
check("Room maps the legacy local_payload table", "LocalCouncilDatabase" in store and "local_payload" in (ROOT / "app/src/main/java/com/aicouncil/app/data/local/LocalPayloadEntity.java").read_text(encoding="utf-8"))
check("migration allow-list contains only history/projects/drafts/mode", '"history", "projects", "draftPrompt", "draftFollowUp", "draftMode"' in store and "apiKey" not in store)
check("Room writes are queued away from the main thread", "storage.execute" in store and "awaitIo" in store)
check("Compose dashboard is the single launcher", "ComposeDashboardActivity" in manifest and manifest.count("android.intent.category.LAUNCHER") == 1)
check("AgentActivity is internal, not a second launcher", '.AgentActivity" android:exported="false"' in manifest and manifest.count("AgentActivity") == 1)
check("full council and agent screens remain registered", '.MainActivity" android:exported="false"' in manifest and '.AgentActivity" android:exported="false"' in manifest)
check("separate bounded executors are wired by a tracked script", "AppExecutors.council()" in executor_script and "AppExecutors.search()" in executor_script)
check("workflow installs Android API 37", "platforms;android-37" in workflow)
check("workflow applies the executor split", "apply_runtime_architecture.py" in workflow)
check("MainActivity validator has no network fallback", "urllib" not in restore and "raw.githubusercontent.com" not in restore)
check("workflow has UI-test diagnostics artifact", "android-ui-diagnostics-" in workflow)
check("workflow has extended emulator boot window", "emulator-boot-timeout: 1200" in workflow)
check("Room migration regression test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/LocalDataStoreRoomTest.java").is_file())
check("Compose semantics test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/ComposeDashboardSemanticsTest.kt").is_file())

if errors:
    print("Architecture verification failed: %d checks" % len(errors))
    sys.exit(1)
print("Architecture verification passed")
