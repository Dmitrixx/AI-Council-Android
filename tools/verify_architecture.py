#!/usr/bin/env python3
"""Verify the architecture migration, tracked sources, and offline-safe build wiring."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
errors = []

def check(label, condition):
    if condition:
        print("PASS:", label)
    else:
        errors.append(label)
        print("FAIL:", label)

gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
manifest_path = ROOT / "app/src/main/AndroidManifest.xml"
store = (ROOT / "app/src/main/java/com/aicouncil/app/LocalDataStore.java").read_text(encoding="utf-8")
executors = (ROOT / "app/src/main/java/com/aicouncil/app/AppExecutors.java").read_text(encoding="utf-8")
workflow = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
restore = (ROOT / ".github/scripts/apply_mainactivity_extract_all.py").read_text(encoding="utf-8")
executor_script = (ROOT / ".github/scripts/apply_runtime_architecture.py").read_text(encoding="utf-8")
activity = ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java"

check("complete MainActivity is checked into the repository", activity.is_file() and activity.stat().st_size > 100000)
check("compileSdk 37.2 and Kotlin Compose are enabled", "version = release(37)" in gradle and "minorApiLevel = 2" in gradle and "enableKotlin = true" in gradle and "compose true" in gradle)
check("minSdk 23 and targetSdk 36 are preserved", "minSdk 23" in gradle and "targetSdk 36" in gradle)
check("Java and Kotlin bytecode targets are aligned to 11", "sourceCompatibility JavaVersion.VERSION_11" in gradle and "targetCompatibility JavaVersion.VERSION_11" in gradle)
check("Compose compiler implementation is resolved from Maven Central", "org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.4.10" in gradle and "apply plugin: 'org.jetbrains.kotlin.plugin.compose'" in gradle)
check("Material 3 uses the minSdk-23 compatible stable BOM", "androidx.compose.material3:material3" in gradle and "compose-bom:2026.09.00" in gradle and "2026.12.00" not in gradle)
check("Room runtime and Java annotation processor are present", "room-runtime:2.8.5" in gradle and "room-compiler:2.8.5" in gradle)
entity = ROOT / "app/src/main/java/com/aicouncil/app/data/local/LocalPayloadEntity.java"
check("Room maps the legacy local_payload table", "LocalCouncilDatabase" in store and entity.is_file() and 'tableName = "local_payload"' in entity.read_text(encoding="utf-8"))
check("migration allow-list contains only history/projects/drafts/mode", '"history", "projects", "draftPrompt", "draftFollowUp", "draftMode"' in store and "apiKey" not in store)
check("Room writes are queued away from the main thread", "storage.execute" in store and "awaitIo" in store)

android_ns = "{http://schemas.android.com/apk/res/android}"
manifest_root = ET.parse(str(manifest_path)).getroot()
application = manifest_root.find("application")
activities = {node.attrib.get(android_ns + "name"): node for node in application.findall("activity")}
launchers = []
for name, node in activities.items():
    for intent in node.findall("intent-filter"):
        actions = [item.attrib.get(android_ns + "name") for item in intent.findall("action")]
        categories = [item.attrib.get(android_ns + "name") for item in intent.findall("category")]
        if "android.intent.action.MAIN" in actions and "android.intent.category.LAUNCHER" in categories:
            launchers.append(name)

check("AgentOS Workspace is the single launcher", launchers == [".ui.dashboard.AgentOSWorkspaceActivity"] and activities.get(".ui.dashboard.AgentOSWorkspaceActivity", {}).attrib.get(android_ns + "exported") == "true")
check("legacy Compose dashboard is internal during migration", ".ui.dashboard.ComposeDashboardActivity" in activities and activities[".ui.dashboard.ComposeDashboardActivity"].attrib.get(android_ns + "exported") == "false")
check("AgentActivity is internal and has no second launcher", ".AgentActivity" in activities and activities[".AgentActivity"].attrib.get(android_ns + "exported") == "false" and not activities[".AgentActivity"].findall("intent-filter"))
check("full council and agent screens remain registered internally", ".MainActivity" in activities and activities[".MainActivity"].attrib.get(android_ns + "exported") == "false" and ".AgentActivity" in activities and activities[".AgentActivity"].attrib.get(android_ns + "exported") == "false")
check("council, search, IO and Room storage methods are defined and wired", all(("ExecutorService " + name + "()") in executors for name in ("background", "council", "search", "io", "storage")) and all(marker in executor_script for marker in ("AppExecutors.council()", "AppExecutors.search()", "AppExecutors.io()")))
check("workflow installs Android API 37.2 extension 25 package", "platforms;android-37.2-ext25" in workflow)
check("workflow applies the executor split", "apply_runtime_architecture.py" in workflow)
check("MainActivity validator has no network fallback", "urllib" not in restore and "raw.githubusercontent.com" not in restore)
check("pull-request CI does not boot an Android emulator", all(marker not in workflow for marker in ("android-emulator-runner", "emulator-boot-timeout", "android-ui-diagnostics-")))
check("workflow intentionally skips assembling an installable debug APK", "testDebugUnitTest" in workflow and "assembleRelease" in workflow and "app:assembleDebug" not in workflow and "app/build/outputs/apk/debug/app-debug.apk" not in workflow)
check("workflow publishes the signed release APK and SHA-256 checksum as an artifact", "ai-council-release-apk-" in workflow and "app-release.apk.sha256" in workflow and "Build signed release APK" in workflow and "actions/upload-artifact@" in workflow)
check("push builds are enabled for every repository branch", "branches:\n      - '**'" in workflow)
check("all non-fork builds prepare the persistent release signing key", "id: release_signing" in workflow and "ANDROID_KEYSTORE_BASE64" in workflow and "steps.release_signing.outputs.available == 'true'" in workflow)
check("public GitHub Releases are restricted to main while signed APK artifacts remain available on feature branches", "assembleRelease" in workflow and "Publish signed release only from main" in workflow and "github.ref == 'refs/heads/main'" in workflow and "gh release create" in workflow and "ai-council-release-apk-" in workflow)
check("release publishing uses the scoped GITHUB_TOKEN and contents write permission", "contents: write" in workflow and "GH_TOKEN: ${{ github.token }}" in workflow and "publish_available == 'true'" in workflow and "secrets.RELEASE_TOKEN" not in workflow)
check("release failure diagnostics identify the scoped GITHUB_TOKEN", "Check that GITHUB_TOKEN" in workflow and "RELEASE_TOKEN" not in workflow)
check("workflow runs once per branch push without a duplicate pull_request trigger", "branches:\n      - '**'" in workflow and "pull_request:" not in workflow)
check("signed APK and checksum remain available as Actions artifacts independently of release publication", "ai-council-release-apk-" in workflow and "app-release.apk.sha256" in workflow and "continue-on-error: true" in workflow)
check("each build receives a unique GitHub Release tag", 'tag="v${version}-build.${build_number}"' in workflow)
check("Gradle assigns monotonically increasing CI version codes", "System.getenv('GITHUB_RUN_NUMBER')" in gradle and "Math.max(baseVersionCode, ciBuildNumber)" in gradle and "versionCode resolvedVersionCode" in gradle)
check("release PKCS12 signing uses the store password for the private key", "keyPassword releaseStorePassword" in gradle and "ANDROID_KEY_PASSWORD" not in workflow)
check("push and pull-request builds from the same branch share one concurrency slot", "github.head_ref || github.ref_name" in workflow)
check("Maven Central HTTP 429 errors receive six exponential-backoff attempts", "for attempt in 1 2 3 4 5 6" in workflow and "Maven Central rate limit (HTTP 429)" in workflow and "delay=$((attempt * 20))" in workflow)
check("Room migration regression test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/LocalDataStoreRoomTest.java").is_file())
runtime_root = ROOT / "app/src/main/java/com/aicouncil/app/runtime"
runtime_repository = runtime_root / "AgentOSRuntimeRepository.java"
runtime_database = runtime_root / "AgentOSRuntimeDatabase.java"
runtime_dao = runtime_root / "AgentOSRuntimeDao.java"
check("AgentOS durable runtime uses a separate Room database", runtime_database.is_file() and runtime_dao.is_file() and "agentos_runtime_v1.db" in runtime_database.read_text(encoding="utf-8"))
check("AgentOS runtime persists runs, steps and append-only events", all((runtime_root / name).is_file() for name in ("AgentOSRunEntity.java", "AgentOSRunStepEntity.java", "AgentOSRuntimeEventEntity.java")) and all(marker in runtime_repository.read_text(encoding="utf-8") for marker in ("transitionRun(", "beginStep(", "completeStep(", "appendEventInternal(")))
check("AgentOS runtime uses state-machine transitions and idempotency keys", "RunStateMachine.transition(previous, next)" in runtime_repository.read_text(encoding="utf-8") and "getStepByIdempotencyKey" in runtime_repository.read_text(encoding="utf-8") and "Idempotency key was reused with different step input" in runtime_repository.read_text(encoding="utf-8"))
check("AgentOS runtime redacts persisted prompts, tool inputs and event payloads", all(marker in runtime_repository.read_text(encoding="utf-8") for marker in ("SecretRedactor.redact(", "redactJson(inputJson", "redactJson(payload")))
check("AgentOS runtime persistence instrumentation test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/AgentOSRuntimeRepositoryTest.java").is_file())
workspace_entry = (ROOT / "app/src/main/java/com/aicouncil/app/ui/dashboard/AgentOSWorkspaceActivity.kt").read_text(encoding="utf-8")
agent_entry = (ROOT / "app/src/main/java/com/aicouncil/app/AgentActivity.java").read_text(encoding="utf-8")
council_entry = (ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java").read_text(encoding="utf-8")
check("AgentOS creates a durable Run before opening a compatibility execution screen", "createAndStartRunAsync(" in workspace_entry and 'putExtra("agentos_run_id", runId)' in workspace_entry)
check("single-agent execution persists terminal and interrupted states", "finishRunAsync(" in agent_entry and "interruptRunAsync(" in agent_entry and "RunStateMachine.Status.CANCELLED" in agent_entry and "RunStateMachine.Status.FAILED" in agent_entry)
check("multi-agent compatibility execution persists terminal and interrupted states", "finishRunAsync(" in council_entry and "interruptRunAsync(" in council_entry and 'getStringExtra("agentos_run_id")' in council_entry)
runtime_instrumentation_test = ROOT / "app/src/androidTest/java/com/aicouncil/app/AgentOSRuntimeRepositoryTest.java"
check("durable runtime terminal result is immutable and instrumented", runtime_instrumentation_test.is_file() and "terminalResultAndErrorArePersistedAndCannotBeOverwritten" in runtime_instrumentation_test.read_text(encoding="utf-8"))

check("Provider catalog reads existing four slots without copying credentials", all((ROOT / ("app/src/main/java/com/aicouncil/app/" + name)).is_file() for name in ("ProviderConfigRepository.java", "ProviderSecretCodec.java", "ProviderSecretFormat.java")) and "getPrimaryProvider(" in (ROOT / "app/src/main/java/com/aicouncil/app/AgentActivity.java").read_text(encoding="utf-8"))
secret_codec = ROOT / "app/src/main/java/com/aicouncil/app/ProviderSecretCodec.java"
secret_format = ROOT / "app/src/main/java/com/aicouncil/app/ProviderSecretFormat.java"
check("Provider catalog supports both existing encrypted secret encodings", all(marker in secret_format.read_text(encoding="utf-8") for marker in ("SETTINGS_AES_GCM", "COUNCIL_AES_GCM_PACKED")) and "AICouncilKeyV4" in secret_codec.read_text(encoding="utf-8"))
check("Provider secret and endpoint compatibility tests exist", (ROOT / "app/src/test/java/com/aicouncil/app/ProviderSecretFormatTest.java").is_file() and (ROOT / "app/src/test/java/com/aicouncil/app/ProviderConfigRepositoryTest.java").is_file())
check("RunStateMachine JVM tests cover run state transitions", (ROOT / "app/src/test/java/com/aicouncil/app/runtime/RunStateMachineTest.java").is_file())

worker_source = ROOT / "app/src/main/java/com/aicouncil/app/AgentOSAgentWorker.java"
scheduler_source = ROOT / "app/src/main/java/com/aicouncil/app/AgentOSAgentScheduler.java"
background_policy = ROOT / "app/src/main/java/com/aicouncil/app/AgentOSBackgroundToolPolicy.java"
background_policy_test = ROOT / "app/src/test/java/com/aicouncil/app/AgentOSBackgroundToolPolicyTest.java"
worker = worker_source.read_text(encoding="utf-8") if worker_source.is_file() else ""
scheduler = scheduler_source.read_text(encoding="utf-8") if scheduler_source.is_file() else ""
tool_policy = background_policy.read_text(encoding="utf-8") if background_policy.is_file() else ""
manifest_text = manifest_path.read_text(encoding="utf-8")
check("AgentOS background runtime keeps minSdk 23 with compatible WorkManager 2.11.2", "minSdk 23" in gradle and "androidx.work:work-runtime:2.11.2" in gradle and "work-runtime:2.12.0" not in gradle)
check("AgentOS WorkManager foreground service is declared with dataSync permissions", all(marker in manifest_text for marker in ("android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_DATA_SYNC", "androidx.work.impl.foreground.SystemForegroundService", 'android:foregroundServiceType="dataSync"')))
check("AgentOS background scheduler uses unique network-constrained work", all(marker in scheduler for marker in ("NetworkType.CONNECTED", "enqueueUniqueWork", "ExistingWorkPolicy.KEEP", "agentos-agent-run-")))
check("AgentOS runtime repository imports redaction and workspace adapters", all(marker in runtime_repository.read_text(encoding="utf-8") for marker in ("import com.aicouncil.app.SecretRedactor;", "import com.aicouncil.app.ui.dashboard.AgentOSWorkspaceStore;")))
check("AgentOS background work can pause and resume from the Tasks screen", "AgentOSAgentScheduler.pauseTask(context, item.id)" in workspace_entry and "AgentOSAgentScheduler.resumeTask(context, item.id)" in workspace_entry and "public static boolean pauseTask(" in scheduler and "public static boolean resumeTask(" in scheduler)
check("AgentOS idempotency keys include the logical step index and have JVM tests", "AgentOSIdempotencyKey.create(" in worker and "stepIndex" in (ROOT / "app/src/main/java/com/aicouncil/app/AgentOSIdempotencyKey.java").read_text(encoding="utf-8") and (ROOT / "app/src/test/java/com/aicouncil/app/AgentOSIdempotencyKeyTest.java").is_file())
check("AgentOS interrupted tool checkpoints can resume with the same key", "repository.pauseStep(runId, key" in worker and "if (\"PAUSED\".equals(existing.status))" in runtime_repository.read_text(encoding="utf-8") and "pausedToolCheckpointCanResumeWithSameIdempotencyKey" in (ROOT / "app/src/androidTest/java/com/aicouncil/app/AgentOSRuntimeRepositoryTest.java").read_text(encoding="utf-8"))
check("AgentOS WorkManager runs use unique foreground notification IDs", "NOTIFICATION_ID_BASE + (getId().hashCode()" in worker)
check("AgentOS Runtime pause persists when WorkManager stops the Worker", "AgentOSRuntimeRepository.pauseRunAsync(" in worker and "public static boolean pauseRunAsync(" in runtime_repository.read_text(encoding="utf-8"))
check("direct AgentOS runs receive stable task identities for history", workspace_entry.count("val effectiveTaskId = taskId.ifBlank") >= 2)

check("AgentOS background agent has a foreground notification and explicit cancellation", all(marker in worker for marker in ("setForegroundAsync(", "createCancelPendingIntent(getId())", "isStopped()", "pauseRun(")))
check("AgentOS transcript recovery uses an additive Room migration", "conversationJson" in (runtime_root / "AgentOSRunEntity.java").read_text(encoding="utf-8") and "MIGRATION_1_2" in runtime_database.read_text(encoding="utf-8") and "conversation_json TEXT NOT NULL DEFAULT ''" in runtime_database.read_text(encoding="utf-8") and "config.conversationJson = run.conversationJson" in worker and "onConversationUpdated(String conversationJson)" in worker)
check("AgentOS provider and MCP settings stay inside the workspace", "ProviderSettingsDialog(" in workspace_entry and "AgentConnectionSettingsDialog(" in workspace_entry and "onManageModels = { providerSettingsDialog = true }" in workspace_entry and "onManageAgent = { agentConnectionDialog = true }" in workspace_entry)
check("AgentOS settings and MCP navigation do not launch legacy Activities", "Intent(activity, MainActivity::class.java).putExtra(\"workspace_screen\", 2)" not in workspace_entry and "AgentActivity::class.java" not in workspace_entry and "startActivity(Intent(activity, AgentActivity" not in workspace_entry)
check("AgentOS background runs are enqueued even when the workspace Activity is finishing", "if (backgroundAgent) {" in workspace_entry[workspace_entry.find("if (isFinishing || isDestroyed)"):workspace_entry.find("if (runId.isNullOrBlank())")] and "AgentOSAgentScheduler.enqueue(applicationContext, runId)" in workspace_entry[workspace_entry.find("if (isFinishing || isDestroyed)"):workspace_entry.find("if (runId.isNullOrBlank())")])
main_activity_source = (ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java").read_text(encoding="utf-8")
check("Council execution bridge hides old navigation when launched by AgentOS", "AGENTOS · ВЫПОЛНЕНИЕ ЗАДАЧИ" in main_activity_source and "if (!returnToComposeAfterTask) root.addView(nav, navParams)" in main_activity_source)
launcher_tests = (ROOT / "app/src/androidTest/java/com/aicouncil/app/AgentOSLauncherTest.kt").read_text(encoding="utf-8")
check("AgentOS launcher tests cover native provider and MCP settings surfaces", "providerSettingsOpenInsideAgentOSWorkspace" in launcher_tests and "agentAndMcpSettingsOpenInsideAgentOSWorkspace" in launcher_tests)
check("AgentOS background tool policy is read-only and allow-listed", background_policy.is_file() and all(marker in tool_policy for marker in ('"calculate"', '"web_search"', '"read_url"', "requiresConfirmation")) and "AgentOSBackgroundToolPolicy.requireAllowed(" in worker and background_policy_test.is_file())
check("AgentOS background worker does not register MCP or webhook tools", all(marker not in worker for marker in ("new McpClient(", "UserWebhookTool", "mcpToken", "webhook_")))
council_entry_start = workspace_entry.find("fun runCouncil")
agent_entry_start = workspace_entry.find("fun runAgent")
runtime_helper_start = workspace_entry.find("private fun startWithDurableRun")
council_block = workspace_entry[council_entry_start:agent_entry_start] if council_entry_start >= 0 and agent_entry_start > council_entry_start else ""
agent_block = workspace_entry[agent_entry_start:runtime_helper_start] if agent_entry_start >= 0 and runtime_helper_start > agent_entry_start else ""
check("AgentOS WorkManager path is used only for single-agent tasks", "startWithDurableRun(task, effectiveTaskId, \"multi_agent_review\"" in council_block and "backgroundAgent = true" not in council_block and "backgroundAgent = true" in agent_block and "AgentOSAgentScheduler.enqueue(applicationContext, runId)" in workspace_entry)
check("AgentOS background agent shares the real step counter with durable tool checkpoints", "final int[] currentStep = new int[]{0}" in worker and worker.count("currentStep))") >= 3 and "currentStep[0] = step" in worker)
check("legacy Council recovery cannot interrupt a WorkManager agent run", "recoverInterruptedCouncilRun(this)" in workspace_entry and "pauseAgentRun(" in agent_entry and "recoverInterruptedRun(this)" not in agent_entry)
check("legacy Council destruction recovers only the Council route", "recoverInterruptedCouncilRun(this)" in council_entry and "recoverInterruptedRun(this)" not in council_entry)

check("Compose semantics test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/ComposeDashboardSemanticsTest.kt").is_file())
check("serial IO executor smoke test exists", (ROOT / "tools/desktop_smoke/src/com/aicouncil/app/AppExecutorsSmokeTest.java").is_file())


compose_path = ROOT / "app/src/main/java/com/aicouncil/app/ui/dashboard/ComposeDashboardActivity.kt"
compose = compose_path.read_text(encoding="utf-8") if compose_path.is_file() else ""
check("legacy Compose dashboard remains available during migration", all(marker in compose for marker in ("ВАША ЗАДАЧА", "РЕЖИМ АНАЛИЗА", "Запустить совет", "Состав команды")))
check("all five analysis modes remain visible", all(marker in compose for marker in ("Быстрый", "Совет", "Проверка", "Разбор", "Авто")))
check("main CTA hands task, selected mode and auto-run to MainActivity", all(marker in compose for marker in ('putExtra("workspace_task"', 'putExtra("workspace_mode"', 'putExtra("workspace_auto_run", true)')))
check("web-search setting is handed to the existing request flow", 'putExtra("workspace_web_search", web)' in compose)
check("material import opens the existing OCR screen", 'putExtra("workspace_open_import", true)' in compose and "showImportSheet" in (ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java").read_text(encoding="utf-8"))
main_source = (ROOT / "app/src/main/java/com/aicouncil/app/MainActivity.java").read_text(encoding="utf-8")
check("MainActivity consumes Compose task/mode/search/import extras", all(marker in main_source for marker in ('hasExtra("workspace_task")', 'hasExtra("workspace_mode")', 'hasExtra("workspace_web_search")', 'workspace_auto_run')))
check("workspace hand-off instrumentation test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceIntentHandoffTest.java").is_file())
check("legacy Compose dashboard regression test remains during migration", (ROOT / "app/src/androidTest/java/com/aicouncil/app/ComposeDashboardSemanticsTest.kt").is_file() and all(marker in (ROOT / "app/src/androidTest/java/com/aicouncil/app/ComposeDashboardSemanticsTest.kt").read_text(encoding="utf-8") for marker in ("ВАША ЗАДАЧА", "РЕЖИМ АНАЛИЗА", "Запустить совет")))
check("AgentOS launcher instrumentation test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/AgentOSLauncherTest.kt").is_file())


workspace_main = ROOT / "app/src/main/java/com/aicouncil/app/ui/dashboard/ComposeDashboardActivity.kt"
workspace = workspace_main.read_text(encoding="utf-8") if workspace_main.is_file() else ""
check("Compose restores and persists draft/mode/search preferences", all(marker in workspace for marker in ['getSharedPreferences("settings"', 'putString("draftPrompt"', 'putInt("mode"', 'putBoolean("webSearchEnabled"']))
check("legacy draftMode Int and String values are both handled", "settings.getInt(\"draftMode\"" in workspace and "settings.getString(\"draftMode\"" in workspace and "ClassCastException" in workspace)
check("workspace respects strict local-only search policy", "enabled = !localOnlyMode" in workspace and "webSearch = !localOnlyMode" in workspace)
check("workspace follows saved/system light and dark theme", "UiThemePolicy.useLightTheme" in workspace and "lightColorScheme(" in workspace and "darkColorScheme(" in workspace)
check("configured provider status is based on saved endpoint/model pairs", '"url$index"' in workspace and '"model$index"' in workspace and '"МОДЕЛИ $configuredProviders/4"' in workspace)
check("MainActivity restores the latest Compose draft before Room fallback", 'prefs.getString("draftPrompt", null)' in main_source and 'dataStore.getString("draftPrompt", "")' in main_source)
check("MainActivity mirrors drafts and mode to the shared preference contract", all(marker in main_source for marker in ('.putString("draftPrompt", savedPrompt)', '.putString("draftFollowUp", savedFollowUp)', '.putInt("mode", savedMode)')))
check("workspace preference and privacy regression tests exist", (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspacePreferencesPersistenceTest.kt").is_file())
check("Compose task, mode and run controls expose stable accessibility test tags", all(marker in workspace for marker in ('testTag("workspace.taskInput")', 'testTag("workspace.mode.$index")', 'testTag("workspace.run")')))


check("workspace respects system-bar safe area and contrast-aware role palette", ".statusBarsPadding()" in workspace and "roleBlue" in workspace and "roleAmber" in workspace)
workspace_state_test = ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspacePreferencesPersistenceTest.kt"
workspace_state_source = workspace_state_test.read_text(encoding="utf-8") if workspace_state_test.is_file() else ""
check("workspace preference tests use current Compose testing v2 API", "junit4.v2.createEmptyComposeRule" in workspace_state_source)
check("legacy draftMode Int and String migration paths are covered", "acceptsLegacyIntegerDraftMode" in workspace_state_source and 'putString("draftMode", "4")' in workspace_state_source)


workspace_result_card = all(marker in workspace for marker in (
    "LatestResultCard(", "Последний результат", "workspace.latestResult.details",
    'putExtra("workspace_return_to_compose", true)',
    "openLatestResultDetails(focusFollowUp = false)",
    "onCopyLatestResult"
))
check("Compose shows the latest answer and offers copy/details actions", workspace_result_card)
check("MainActivity persists latest result and returns to Compose after a completed request", all(marker in main_source for marker in (
    "persistWorkspaceLatestResult(task, finalResult, mode, hasFailure, resultWasInterrupted)",
    "returnToComposeAfterTask",
    "dataStore.flush()",
    "finish();"
)))
check("MainActivity can reopen the complete legacy expert/coordinator report", all(marker in main_source for marker in (
    'getBooleanExtra("workspace_open_latest_result", false)',
    "restoreLatestWorkspaceResult()",
    "renderResultCards(result)"
)))
check("Compose latest-result presentation regression test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceResultPresentationTest.kt").is_file())
check("legacy detailed-result restoration test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceLatestResultDetailsTest.java").is_file())


check("Compose returns to the workspace after a real council run", 'putExtra("workspace_return_to_compose", true)' in workspace)
check("Compose renders a last-result card with copy and detailed report actions", all(marker in workspace for marker in ("LatestResultCard(", "workspace.latestResult", "workspace.latestResult.details", "onCopyLatestResult")))
check("MainActivity stores the latest result only after Room history is written", all(marker in main_source for marker in ("saveToHistory(task, finalResult, mode)", "persistWorkspaceLatestResult(task, finalResult, mode, hasFailure, resultWasInterrupted)", "dataStore.flush()")))
check("MainActivity restores detailed report without rerunning the models", all(marker in main_source for marker in ('workspace_open_latest_result', "restoreLatestWorkspaceResult()", "renderResultCards(result)")))
check("Compose result presentation test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceResultPresentationTest.kt").is_file())
check("full Room result restoration test exists", (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceLatestResultDetailsTest.java").is_file())


check("latest result snapshot is capped and stored without provider configuration", "limitText(safeResult, 60000)" in main_source and "workspaceLatestResult" in main_source and "apiKey" not in main_source[main_source.find("private void persistWorkspaceLatestResult"):main_source.find("private void restoreLatestWorkspaceResult")])
check("detailed report prefers the full Room history answer to the bounded snapshot", all(marker in main_source for marker in ("authoritative full response and dialogue from Room history", 'new JSONArray(dataStore.getString("history", "[]"))', 'item.optString("answer", "")', "fullAnswer")))
check("result presentation test covers both normal and partial/truncated answers", all(marker in (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceResultPresentationTest.kt").read_text(encoding="utf-8") for marker in ("rendersLatestResultAndStructuredCouncilRoles", "showsInterruptedAndTruncatedResultStates")))
check("Room detail test verifies full result restoration", "assertEquals(\"The complete Room answer must replace its bounded snapshot\"" in (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceLatestResultDetailsTest.java").read_text(encoding="utf-8"))


check("Compose renders structured expert/coordinator sections from CouncilResultModel", all(marker in workspace for marker in ("CouncilResultModel.parse(task, mode, result, durations)", "ExpertSummaryCard(", "workspace.latestResult.expertsToggle", "workspace.latestResult.coordinator")))
check("Compose exposes a continuation route into the existing follow-up form", 'putExtra("workspace_focus_followup", focusFollowUp)' in workspace and "onContinueDialogue" in workspace)
check("MainActivity opens the previous result and focuses the existing follow-up input", all(marker in main_source for marker in ('getBooleanExtra("workspace_focus_followup", false)', "followUpInput.requestFocus()", "showSoftInput(followUpInput")))
check("structured council result parser JVM tests exist", (ROOT / "app/src/test/java/com/aicouncil/app/CouncilResultModelTest.java").is_file())
check("Compose result tests assert three experts and the separate coordinator", all(marker in (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceResultPresentationTest.kt").read_text(encoding="utf-8") for marker in ("workspace.latestResult.expert.0", "workspace.latestResult.expert.1", "workspace.latestResult.expert.2", "workspace.latestResult.coordinator")))


result_model_source = (ROOT / "app/src/main/java/com/aicouncil/app/CouncilResultModel.java").read_text(encoding="utf-8")
check("Compose consumes the shared structured CouncilResultModel parser and measured slot durations", "CouncilResultModel.parse(task, mode, result, durations)" in workspace and all(marker in result_model_source for marker in ("public final List<ExpertResult> experts", "public final ExpertResult coordinator", "public final boolean interrupted")))
check("Compose exposes each independent expert and the separate coordinator", all(marker in workspace for marker in ("workspace.latestResult.expert.$index", "workspace.latestResult.coordinator", "ExpertSummaryCard(")))
check("follow-up reuses MainActivity's existing input and keyboard route", all(marker in main_source for marker in ('getBooleanExtra("workspace_focus_followup", false)', "followUpInput.requestFocus()", "showSoftInput(followUpInput")))
check("CouncilResultModel pure-Java contract tests exist", (ROOT / "app/src/test/java/com/aicouncil/app/CouncilResultModelTest.java").is_file())
check("Compose result test covers all four structured roles", all(marker in (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceResultPresentationTest.kt").read_text(encoding="utf-8") for marker in ("workspace.latestResult.expert.0", "workspace.latestResult.expert.1", "workspace.latestResult.expert.2", "workspace.latestResult.coordinator", "workspace.latestResult.continue")))


check("successful and failed follow-ups refresh the latest Compose result snapshot", all(marker in main_source for marker in ("runFollowUp()", "saveToHistory(originalTask, latestFollowUpResult, lastCompletedMode)", "latestFollowUpResult, lastCompletedMode, failed, false", "persistWorkspaceLatestResult(")))
check("cancelled follow-up does not overwrite the previous result", "if (!cancelRequested)" in main_source[main_source.find("private void runFollowUp"):main_source.find("private JSONArray copyDialogueForRequest")])
check("continue-dialogue launch focuses the existing follow-up editor", all(marker in main_source for marker in ('getBooleanExtra("workspace_focus_followup", false)', "followUpInput.requestFocus()", "showSoftInput(followUpInput")))
check("Compose action routes to the existing follow-up field", 'putExtra("workspace_focus_followup", focusFollowUp)' in workspace and "openLatestResultDetails(focusFollowUp = true)" in workspace)
check("CouncilResultModel parser contract tests exist", (ROOT / "app/src/test/java/com/aicouncil/app/CouncilResultModelTest.java").is_file())
check("follow-up route regression asserts the existing editor is focused", "followUp.isShown() && followUp.hasFocus()" in (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceLatestResultDetailsTest.java").read_text(encoding="utf-8"))


check("real per-slot durations are persisted and consumed by Compose result cards", all(marker in main_source for marker in ('putString("workspaceLatestDurations", durationValues.toString())', "streamingExpertDurationMs")) and "CouncilResultModel.parse(task, mode, result, durations)" in workspace)
check("follow-up updates the selected slot duration before refreshing the latest result", "streamingExpertDurationMs[expertIndex] = Math.max(0L, System.currentTimeMillis() - started)" in main_source)
check("JVM and Compose tests cover expert, coordinator and duration mapping", all(marker in (ROOT / "app/src/test/java/com/aicouncil/app/CouncilResultModelTest.java").read_text(encoding="utf-8") for marker in ("separatesThreeIndependentExpertsFromCoordinator", "assertEquals(1500L, result.coordinator.durationMs)")) and all(marker in (ROOT / "app/src/androidTest/java/com/aicouncil/app/WorkspaceResultPresentationTest.kt").read_text(encoding="utf-8") for marker in ('"workspace.latestResult.coordinator"', '"1.2 с"', '"1.5 с"')))

if errors:
    print("Architecture verification failed: %d checks" % len(errors))
    sys.exit(1)
print("Architecture verification passed")
