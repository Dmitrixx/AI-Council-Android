package com.aicouncil.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.pm.ServiceInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.Data;
import androidx.work.ForegroundInfo;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.aicouncil.app.runtime.AgentOSRunEntity;
import com.aicouncil.app.runtime.AgentOSRunStepEntity;
import com.aicouncil.app.runtime.AgentOSRuntimeRepository;
import com.aicouncil.app.runtime.AgentOSRunBudgetPolicy;
import com.aicouncil.app.runtime.RunStateMachine;
import com.aicouncil.app.ui.dashboard.AgentOSWorkspaceStore;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * First background AgentOS executor.
 *
 * It deliberately exposes only read-only tools (calculator, search, public URL fetch).
 * MCP, webhooks, file writes and other side effects stay out of background execution
 * until the durable approval UI is implemented.
 */
public final class AgentOSAgentWorker extends Worker {
    public static final String INPUT_RUN_ID = "agentos_run_id";
    private static final String TAG = "AgentOSAgentWorker";
    private static final String CHANNEL_ID = "agentos_agent_work";
    private static final int NOTIFICATION_ID_BASE = 5301;

    private volatile AgentLoopEngine activeEngine;
    private volatile WebSearchService activeSearch;
    private volatile WebPageFetchClient activeFetcher;
    private volatile String activeRunId = "";
    private volatile String activeTaskId = "";
    private volatile boolean completedNormally;

    public AgentOSAgentWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        final Context context = getApplicationContext();
        activeRunId = getInputData().getString(INPUT_RUN_ID);
        if (activeRunId == null || activeRunId.trim().isEmpty()) {
            completedNormally = true;
            return Result.failure();
        }

        ExecutorService toolPool = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "agentos-agent-tool");
            thread.setDaemon(true);
            return thread;
        });
        AgentOSRuntimeRepository runtime = new AgentOSRuntimeRepository(context);
        try {
            setForegroundAsync(createForegroundInfo(context)).get(15, TimeUnit.SECONDS);
            if (isStopped()) {
                AgentOSRunEntity stoppedBeforeStart = runtime.getRun(activeRunId);
                if (stoppedBeforeStart != null) {
                    pauseRun(context, runtime, activeRunId, stoppedBeforeStart.taskId,
                            "Background work was stopped before the agent started");
                }
                completedNormally = true;
                return Result.retry();
            }

            AgentOSRunEntity run = runtime.getRun(activeRunId);
            if (run == null) {
                completedNormally = true;
                return Result.failure();
            }
            activeTaskId = run.taskId;

            RunStateMachine.Status state = parseStatus(run.status);
            if (RunStateMachine.isTerminal(state)) {
                completedNormally = true;
                return Result.success();
            }
            if (state == RunStateMachine.Status.PAUSED) {
                runtime.transitionRun(run.id, RunStateMachine.Status.RUNNING);
            } else if (state == RunStateMachine.Status.QUEUED) {
                runtime.transitionRun(run.id, RunStateMachine.Status.PLANNING);
                runtime.transitionRun(run.id, RunStateMachine.Status.RUNNING);
            } else if (state == RunStateMachine.Status.PLANNING) {
                runtime.transitionRun(run.id, RunStateMachine.Status.RUNNING);
            } else if (state != RunStateMachine.Status.RUNNING) {
                completedNormally = true;
                return Result.failure();
            }

            AgentOSWorkspaceStore.resumeAgentRun(context, run.taskId);
            runtime.recordEvent(run.id, "", "BACKGROUND_WORK_STARTED",
                    payload("workerId", getId().toString()));

            AgentOSWorkspaceStore.AgentProfile profile =
                    AgentOSWorkspaceStore.getProfile(context, run.agentId);
            RuntimeProvider provider = resolveProvider(context, run.providerId);
            String endpoint = provider == null ? "" : provider.endpoint;
            String model = run.modelId == null || run.modelId.trim().isEmpty()
                    ? (provider == null ? "" : provider.model) : run.modelId.trim();
            String apiKey = provider == null ? "" : provider.apiKey;
            SharedPreferences providerSettings = context.getSharedPreferences(
                    ProviderConfigRepository.SETTINGS_PREFS, Context.MODE_PRIVATE);
            boolean freeOnly = providerSettings.getBoolean("freeOnly", false);
            boolean localOnly = providerSettings.getBoolean("localOnlyMode", false);
            AgentOSProviderAccessPolicy.Decision access = AgentOSProviderAccessPolicy.evaluate(
                    endpoint, provider != null && provider.freeProvider, freeOnly, localOnly);
            if (!access.isAllowed()) {
                return failRun(context, runtime, run, access.getUserMessage());
            }
            if (model.isEmpty()) {
                return failRun(context, runtime, run, "Не выбрана модель для фонового агента.");
            }

            ProviderConfigRepository.SearchCredentials searchCredentials =
                    ProviderConfigRepository.getSearchCredentials(context);
            WebPageFetchClient fetcher = new WebPageFetchClient();
            WebSearchService search = new WebSearchService(
                    toolPool, new WebSearchClient(), fetcher);
            activeFetcher = fetcher;
            activeSearch = search;

            ToolRegistry registry = new ToolRegistry();
            final int[] currentStep = new int[]{0};
            registry.register(new DurableReadOnlyTool(
                    run.id, runtime, BuiltinTools.calculator(), currentStep));
            registry.register(new DurableReadOnlyTool(
                    run.id, runtime,
                    BuiltinTools.webSearch(search,
                            searchCredentials.braveKeyForRequest(),
                            searchCredentials.tavilyKeyForRequest()),
                    currentStep));
            registry.register(new DurableReadOnlyTool(
                    run.id, runtime, UrlTools.readUrl(search, fetcher), currentStep));

            AgentLoopEngine engine = new AgentLoopEngine(new AgentChatClient(), registry);
            activeEngine = engine;

            AgentLoopEngine.Config config = new AgentLoopEngine.Config();
            config.endpoint = endpoint;
            config.model = model;
            config.apiKey = apiKey;
            config.sendAuthorization = LocalAiPolicy.shouldSendAuthorization(endpoint, apiKey);
            config.maxCompletionTokensPerRequest = AgentOSRunBudgetPolicy.DEFAULT_REQUEST_OUTPUT_TOKENS;
            config.maxSteps = Math.max(1, Math.min(12, run.maxSteps));
            config.conversationJson = run.conversationJson;
            if (profile != null) {
                AgentOSAgentProfileConfig.apply(config, profile.getSystemPrompt(),
                        (double) profile.getTemperature());
            }

            AgentLoopEngine.TokenBudgetController tokenBudget = new AgentLoopEngine.TokenBudgetController() {
                @Override public int reserve(int requestedTokens) {
                    return runtime.reserveOutputTokens(run.id, requestedTokens);
                }
                @Override public void settle(int reservedTokens, int actualCompletionTokens,
                                             boolean usageReported, boolean requestMayHaveBeenProcessed) {
                    runtime.settleOutputTokens(run.id, reservedTokens, actualCompletionTokens,
                            usageReported, requestMayHaveBeenProcessed);
                }
                @Override public long remaining() {
                    return runtime.remainingOutputTokens(run.id);
                }
            };

            AgentLoopEngine.Result result = engine.run(
                    config,
                    run.taskSnapshot,
                    () -> isStopped() || Thread.currentThread().isInterrupted(),
                    new AgentLoopEngine.Listener() {
                        @Override public void onStep(int step, int maxSteps) {
                            currentStep[0] = step;
                            runtime.recordEvent(run.id, "", "AGENT_STEP",
                                    payload("step", String.valueOf(step), "maxSteps", String.valueOf(maxSteps)));
                            setProgressAsync(new Data.Builder()
                                    .putInt("step", step)
                                    .putInt("max_steps", maxSteps)
                                    .build());
                        }

                        @Override public void onToolCall(String toolName, String argumentsJson) {
                            runtime.recordEvent(run.id, "", "TOOL_CALL",
                                    payload("tool", toolName, "argumentsLength",
                                            String.valueOf(argumentsJson == null ? 0 : argumentsJson.length())));
                        }

                        @Override public void onToolResult(String toolName, String output, boolean error) {
                            runtime.recordEvent(run.id, "", error ? "TOOL_FAILED" : "TOOL_COMPLETED",
                                    payload("tool", toolName, "error", String.valueOf(error),
                                            "outputLength", String.valueOf(output == null ? 0 : output.length())));
                        }

                        @Override public void onConversationUpdated(String conversationJson) {
                            runtime.saveConversationSnapshot(run.id, conversationJson);
                        }
                    },
                    (toolName, argumentsJson) -> false,
                    tokenBudget
            );

            if (isStopped() || result.cancelled) {
                pauseRun(context, runtime, run.id, run.taskId, "Background work was stopped");
                completedNormally = true;
                return Result.retry();
            }

            if (!result.error.isEmpty()) {
                return failRun(context, runtime, run, result.error);
            }

            String safeResult = SecretRedactor.redact(result.text, apiKey);
            try {
                runtime.finishRun(run.id, RunStateMachine.Status.COMPLETED, safeResult, "");
            } catch (IllegalStateException stateRace) {
                AgentOSRunEntity latest = runtime.getRun(run.id);
                if (latest != null && RunStateMachine.Status.PAUSED.name().equals(latest.status)) {
                    completedNormally = true;
                    return Result.success();
                }
                throw stateRace;
            }
            AgentOSWorkspaceStore.finishAgentRun(context, run.taskId, run.taskSnapshot,
                    safeResult, "", false);
            AgentOSWorkspaceStore.appendConsole(context, "INFO",
                    "Background AgentOS run completed: " + run.id);
            AgentOSWorkspaceStore.addNotice(context, "Агент завершил задачу",
                    "Запуск " + run.id.substring(0, Math.min(8, run.id.length())));
            runtime.recordEvent(run.id, "", "BACKGROUND_WORK_COMPLETED",
                    payload("steps", String.valueOf(result.steps)));
            completedNormally = true;
            return Result.success();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            pauseRun(context, runtime, activeRunId, activeTaskId, "Background worker interrupted");
            completedNormally = true;
            return Result.retry();
        } catch (Exception failure) {
            if (isStopped() || Thread.currentThread().isInterrupted()) {
                pauseRun(context, runtime, activeRunId, activeTaskId,
                        "WorkManager stopped the background agent");
                completedNormally = true;
                return Result.retry();
            }
            AgentOSRunEntity run = runtime.getRun(activeRunId);
            if (run != null && RunStateMachine.Status.PAUSED.name().equals(run.status)) {
                completedNormally = true;
                return Result.success();
            }
            Log.e(TAG, "Background agent run failed: " + failure.getClass().getSimpleName());
            if (run != null) return failRun(context, runtime, run,
                    "Ошибка фонового агента: " + failure.getClass().getSimpleName());
            completedNormally = true;
            return Result.failure();
        } finally {
            if (activeSearch != null) activeSearch.cancelAll();
            if (activeFetcher != null) activeFetcher.cancelAll();
            toolPool.shutdownNow();
        }
    }

    @Override
    public void onStopped() {
        AgentLoopEngine engine = activeEngine;
        if (engine != null) engine.cancelAll();
        WebSearchService search = activeSearch;
        if (search != null) search.cancelAll();
        WebPageFetchClient fetcher = activeFetcher;
        if (fetcher != null) fetcher.cancelAll();
        if (!completedNormally && activeRunId != null && !activeRunId.isEmpty()) {
            AgentOSRuntimeRepository.pauseRunAsync(
                    getApplicationContext(), activeRunId, "WorkManager stopped the background agent");
        }
        super.onStopped();
    }

    private Result failRun(Context context, AgentOSRuntimeRepository runtime,
                           AgentOSRunEntity run, String error) {
        String safe = SecretRedactor.redact(error == null ? "Unknown agent error" : error, null);
        AgentOSRunEntity latest = runtime.getRun(run.id);
        if (latest == null) {
            completedNormally = true;
            return Result.failure();
        }
        RunStateMachine.Status current;
        try {
            current = RunStateMachine.Status.valueOf(latest.status);
        } catch (Exception invalidState) {
            completedNormally = true;
            return Result.failure();
        }
        if (current == RunStateMachine.Status.PAUSED) {
            completedNormally = true;
            return Result.success();
        }
        if (RunStateMachine.isTerminal(current)) {
            completedNormally = true;
            return current == RunStateMachine.Status.FAILED
                    || current == RunStateMachine.Status.TIMED_OUT
                    ? Result.failure() : Result.success();
        }

        try {
            runtime.finishRun(run.id, RunStateMachine.Status.FAILED, "", safe);
        } catch (Exception stateRace) {
            AgentOSRunEntity afterRace = runtime.getRun(run.id);
            if (afterRace != null && RunStateMachine.Status.PAUSED.name().equals(afterRace.status)) {
                completedNormally = true;
                return Result.success();
            }
            completedNormally = true;
            return Result.failure();
        }
        AgentOSWorkspaceStore.finishAgentRun(context, run.taskId, run.taskSnapshot,
                "", safe, false);
        AgentOSWorkspaceStore.appendConsole(context, "WARN",
                "Background AgentOS run failed: " + run.id);
        AgentOSWorkspaceStore.addNotice(context, "Агент завершился с ошибкой", safe);
        completedNormally = true;
        return Result.failure();
    }

    private void pauseRun(Context context, AgentOSRuntimeRepository runtime,
                          String runId, String taskId, String reason) {
        if (runId == null || runId.isEmpty()) return;
        boolean paused = false;
        try {
            AgentOSRunEntity current = runtime.getRun(runId);
            if (current != null) {
                RunStateMachine.Status status = parseStatus(current.status);
                paused = status == RunStateMachine.Status.PAUSED;
                if (!paused && RunStateMachine.canTransition(status, RunStateMachine.Status.PAUSED)) {
                    runtime.transitionRun(runId, RunStateMachine.Status.PAUSED);
                    runtime.recordEvent(runId, "", "BACKGROUND_WORK_PAUSED", payload("reason", reason));
                    paused = true;
                }
            }
        } catch (Exception ignored) { }
        if (paused) AgentOSWorkspaceStore.pauseAgentRun(context, taskId, reason);
    }

    private static RuntimeProvider resolveProvider(Context context, String providerId) {
        if (providerId != null && providerId.startsWith("slot:")) {
            try {
                int index = Integer.parseInt(providerId.substring("slot:".length()));
                ProviderConfigRepository.ProviderConfig selected =
                        ProviderConfigRepository.getProvider(context, index);
                if (selected != null && selected.isConfigured() && selected.isSecretReadable()) {
                    return new RuntimeProvider(selected.endpoint(), selected.model(),
                            selected.apiKeyForRequest(), selected.isFreeProvider());
                }
            } catch (Exception ignored) { }
            // A persisted slot selection is explicit. Never silently switch to another
            // provider when that slot is missing or its secret cannot be read.
            return null;
        }
        ProviderConfigRepository.ProviderConfig primary =
                ProviderConfigRepository.getPrimaryProvider(context);
        if (primary != null && primary.isConfigured() && primary.isSecretReadable()) {
            return new RuntimeProvider(primary.endpoint(), primary.model(),
                    primary.apiKeyForRequest(), primary.isFreeProvider());
        }

        SharedPreferences agent = context.getApplicationContext().getSharedPreferences(
                ProviderConfigRepository.AGENT_PREFS, Context.MODE_PRIVATE);
        String endpoint = agent.getString("endpoint", "");
        String model = agent.getString("model", "");
        ProviderSecretCodec.DecodeResult secret =
                ProviderSecretCodec.decode(agent.getString("s_api", ""));
        if (endpoint == null || model == null || endpoint.trim().isEmpty()
                || model.trim().isEmpty() || !secret.isReadable()) return null;
        ProviderConfigRepository.ProviderConfig matching = ProviderConfigRepository.findMatchingProvider(
                context, endpoint.trim(), model.trim());
        boolean markedFree = matching != null && matching.isSecretReadable()
                && matching.isFreeProvider();
        return new RuntimeProvider(endpoint.trim(), model.trim(), secret.value(), markedFree);
    }

    private static final class RuntimeProvider {
        final String endpoint;
        final String model;
        final String apiKey;
        final boolean freeProvider;
        RuntimeProvider(String endpoint, String model, String apiKey, boolean freeProvider) {
            this.endpoint = endpoint == null ? "" : endpoint;
            this.model = model == null ? "" : model;
            this.apiKey = apiKey == null ? "" : apiKey;
            this.freeProvider = freeProvider;
        }
    }

    private static RunStateMachine.Status parseStatus(String value) {
        try { return RunStateMachine.Status.valueOf(value); }
        catch (Exception invalid) { return RunStateMachine.Status.NEEDS_ATTENTION; }
    }

    private ForegroundInfo createForegroundInfo(Context context) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "AgentOS — выполнение задач", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Уведомления о выполнении агентных задач");
            manager.createNotificationChannel(channel);
        }

        final int notificationId = NOTIFICATION_ID_BASE + (getId().hashCode() & 0x3fffffff);
        Notification notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle("AgentOS")
                .setContentText("ИИ-агент выполняет задачу")
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Остановить",
                        androidx.work.WorkManager.getInstance(context).createCancelPendingIntent(getId()))
                .build();

        if (Build.VERSION.SDK_INT >= 29) {
            return new ForegroundInfo(notificationId, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        }
        return new ForegroundInfo(notificationId, notification);
    }

    private static String payload(String... pairs) {
        JSONObject json = new JSONObject();
        try {
            for (int i = 0; i + 1 < pairs.length; i += 2) json.put(pairs[i], pairs[i + 1]);
            return json.toString();
        } catch (Exception ignored) { return "{}"; }
    }

    private static final class DurableReadOnlyTool implements Tool {
        private final String runId;
        private final AgentOSRuntimeRepository repository;
        private final Tool delegate;
        private final int[] currentStep;

        DurableReadOnlyTool(String runId, AgentOSRuntimeRepository repository,
                             Tool delegate, int[] currentStep) {
            this.runId = runId;
            this.repository = repository;
            this.delegate = delegate;
            this.currentStep = currentStep;
        }

        @Override public String name() { return delegate.name(); }
        @Override public String description() { return delegate.description(); }
        @Override public JSONObject inputSchema() { return delegate.inputSchema(); }
        @Override public boolean requiresConfirmation() { return delegate.requiresConfirmation(); }

        @Override
        public String execute(JSONObject arguments, ChatCompletionsClient.Cancellation cancellation) throws Exception {
            AgentOSBackgroundToolPolicy.requireAllowed(delegate.name(), delegate.requiresConfirmation());
            String key = AgentOSIdempotencyKey.create(
                    delegate.name(), currentStep[0], arguments == null ? "{}" : arguments.toString());
            AgentOSRunStepEntity checkpoint = repository.beginStep(
                    runId, currentStep[0], "READ_ONLY_TOOL", delegate.name(), key,
                    arguments == null ? "{}" : arguments.toString());
            if ("COMPLETED".equals(checkpoint.status)) {
                try { return new JSONObject(checkpoint.outputJson).optString("text", ""); }
                catch (Exception invalid) { return ""; }
            }
            if ("FAILED".equals(checkpoint.status)) return "Предыдущая попытка инструмента завершилась ошибкой: " + checkpoint.error;

            try {
                String output = delegate.execute(arguments, cancellation);
                String storedOutput = output == null ? "" : output;
                if (storedOutput.length() > 9000) {
                    storedOutput = storedOutput.substring(0, 9000) + "\\n…[stored checkpoint truncated]";
                }
                repository.completeStep(runId, key,
                        new JSONObject().put("text", storedOutput).toString(), "");
                return output == null ? "" : output;
            } catch (Exception error) {
                if ((cancellation != null && cancellation.isCancelled())
                        || Thread.currentThread().isInterrupted()) {
                    repository.pauseStep(runId, key, "Tool call interrupted; retry on resume");
                } else {
                    repository.completeStep(runId, key, "{}", error.getClass().getSimpleName());
                }
                throw error;
            }
        }

    }

}
