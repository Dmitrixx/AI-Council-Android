package com.aicouncil.app.runtime;

import android.content.Context;

import com.aicouncil.app.SecretRedactor;
import com.aicouncil.app.ui.dashboard.AgentOSWorkspaceStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.UUID;

/**
 * Durable AgentOS run/step/event store.
 *
 * Call methods from a worker or other background executor, never from the main thread.
 * Run transitions and their trace event are committed in one Room transaction.
 */
public final class AgentOSRuntimeRepository implements AutoCloseable {
    public interface RunStartCallback {
        /** Invoked on AgentOSRuntimeExecutor's background thread. */
        void onReady(String runId, String error);
    }

    /**
     * Creates and starts a durable Run before the legacy compatibility engine is opened.
     * The callback is asynchronous and is never invoked on the caller's UI thread.
     */
    public static boolean createAndStartRunAsync(
            Context context,
            String taskId,
            String taskSnapshot,
            String agentId,
            String providerId,
            String modelId,
            int maxSteps,
            long tokenBudget,
            boolean deferStartUntilWorker,
            RunStartCallback callback) {
        if (context == null || callback == null) return false;
        final Context app = context.getApplicationContext();
        final String id = clean(taskId);
        final String task = clean(taskSnapshot);
        final String agent = clean(agentId);
        final String provider = clean(providerId);
        final String model = clean(modelId);
        return AgentOSRuntimeExecutor.submit(() -> {
            String runId = null;
            String error = "";
            try {
                AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(app);
                AgentOSRunEntity run = repository.createRun(
                        id.isEmpty() ? "manual-" + UUID.randomUUID() : id,
                        task, "", agent, provider, model, "{}", maxSteps, tokenBudget);
                runId = run.id;
                if (!deferStartUntilWorker) {
                    repository.transitionRun(runId, RunStateMachine.Status.PLANNING);
                    repository.transitionRun(runId, RunStateMachine.Status.RUNNING);
                }
            } catch (Exception failure) {
                error = "Не удалось сохранить запуск AgentOS: " + failure.getClass().getSimpleName();
            }
            try { callback.onReady(runId, error); } catch (Exception ignored) { }
        });
    }

    /** Persists a terminal execution result; safe to call more than once. */
    public static boolean finishRunAsync(
            Context context, String runId, RunStateMachine.Status terminalStatus,
            String result, String error) {
        if (context == null || clean(runId).isEmpty() || terminalStatus == null || !isFinished(terminalStatus)) {
            return false;
        }
        final Context app = context.getApplicationContext();
        final String id = runId.trim();
        final String safeResult = clean(result);
        final String safeError = clean(error);
        return AgentOSRuntimeExecutor.submit(() -> {
            try {
                AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(app);
                AgentOSRunEntity current = repository.getRun(id);
                if (current == null) return;
                RunStateMachine.Status previous = parseStatus(current.status);
                if (!RunStateMachine.canTransition(previous, terminalStatus)) return;
                repository.finishRun(id, terminalStatus, safeResult, safeError);
            } catch (Exception failure) {
                android.util.Log.e("AgentOSRuntime", "Unable to persist terminal run state", failure);
            }
        });
    }

    /** Persists a pause when WorkManager stops a running or queued background task. */
    public static boolean pauseRunAsync(Context context, String runId, String reason) {
        if (context == null || clean(runId).isEmpty()) return false;
        final Context app = context.getApplicationContext();
        final String id = runId.trim();
        final String message = clean(reason);
        return AgentOSRuntimeExecutor.submit(() -> {
            try {
                AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(app);
                AgentOSRunEntity current = repository.getRun(id);
                if (current == null) return;
                RunStateMachine.Status status = parseStatus(current.status);
                boolean paused = status == RunStateMachine.Status.PAUSED;
                if (!paused && RunStateMachine.canTransition(status, RunStateMachine.Status.PAUSED)) {
                    repository.transitionRun(id, RunStateMachine.Status.PAUSED);
                    repository.recordEvent(id, "", "BACKGROUND_WORK_PAUSED",
                            jsonPayload("reason", message));
                    paused = true;
                }
                if (paused) AgentOSWorkspaceStore.pauseAgentRun(app, current.taskId, message);
            } catch (Exception failure) {
                android.util.Log.e("AgentOSRuntime", "Unable to persist paused run state", failure);
            }
        });
    }

    /** Marks an Activity-owned execution interrupted when its screen is destroyed. */
    public static boolean interruptRunAsync(Context context, String runId, String reason) {
        return finishRunAsync(context, runId, RunStateMachine.Status.INTERRUPTED, "", reason);
    }

    private final AgentOSRuntimeDatabase database;
    private final AgentOSRuntimeDao dao;

    public AgentOSRuntimeRepository(Context context) {
        this(AgentOSRuntimeDatabase.getInstance(context), false);
    }

    /** Test constructor owns and closes an isolated database instance. */
    public AgentOSRuntimeRepository(Context context, String databaseName) {
        this(AgentOSRuntimeDatabase.createForTests(context, databaseName), true);
    }

    private AgentOSRuntimeRepository(AgentOSRuntimeDatabase database, boolean ownsDatabase) {
        if (database == null) throw new IllegalArgumentException("database");
        this.database = database;
        this.dao = database.runtimeDao();
        this.ownsDatabase = ownsDatabase;
    }

    private final boolean ownsDatabase;

    public synchronized AgentOSRunEntity createRun(
            String taskId,
            String taskSnapshot,
            String parentRunId,
            String agentId,
            String providerId,
            String modelId,
            String planJson,
            int maxSteps,
            long tokenBudget) {
        if (taskId == null || taskId.trim().isEmpty()) throw new IllegalArgumentException("taskId");
        if (taskSnapshot == null || taskSnapshot.trim().isEmpty()) throw new IllegalArgumentException("taskSnapshot");
        final long now = System.currentTimeMillis();
        final AgentOSRunEntity run = new AgentOSRunEntity();
        run.id = UUID.randomUUID().toString();
        run.taskId = taskId.trim();
        run.taskSnapshot = redact(taskSnapshot, 24000);
        run.parentRunId = clean(parentRunId);
        run.agentId = clean(agentId);
        run.providerId = clean(providerId);
        run.modelId = clean(modelId);
        run.status = RunStateMachine.Status.QUEUED.name();
        run.planJson = redactJson(planJson, 16000);
        run.maxSteps = Math.max(1, Math.min(100, maxSteps));
        run.tokenBudget = AgentOSRunBudgetPolicy.normalizeTotal(tokenBudget);
        run.tokenBudgetSpent = 0L;
        run.attempt = 1;
        run.createdAt = now;
        run.updatedAt = now;

        database.runInTransaction(() -> {
            dao.insertRun(run);
            appendEventInternal(run.id, "", "RUN_QUEUED",
                    jsonPayload("status", run.status, "taskId", run.taskId), now);
        });
        return dao.getRun(run.id);
    }

    public synchronized AgentOSRunEntity getRun(String runId) {
        return dao.getRun(runId);
    }

    /** Atomically reserve completion tokens before a model request is sent. */
    public synchronized int reserveOutputTokens(String runId, int requestedTokens) {
        if (runId == null || runId.trim().isEmpty()) throw new IllegalArgumentException("runId");
        final int[] reserved = new int[]{0};
        final long now = System.currentTimeMillis();
        database.runInTransaction(() -> {
            AgentOSRunEntity current = requireRun(runId);
            RunStateMachine.Status status = parseStatus(current.status);
            if (status != RunStateMachine.Status.PLANNING && status != RunStateMachine.Status.RUNNING) return;
            int amount = AgentOSRunBudgetPolicy.reserve(current.tokenBudget, current.tokenBudgetSpent, requestedTokens);
            if (amount <= 0) return;
            current.tokenBudgetSpent += amount;
            current.updatedAt = now;
            dao.updateRun(current);
            long remaining = AgentOSRunBudgetPolicy.remaining(current.tokenBudget, current.tokenBudgetSpent);
            appendEventInternal(runId, "", "MODEL_OUTPUT_TOKENS_RESERVED",
                    jsonPayload("reserved", String.valueOf(amount), "remaining", String.valueOf(remaining)), now);
            reserved[0] = amount;
        });
        return reserved[0];
    }

    /** Settle actual output usage, or keep the reservation if provider billing is uncertain. */
    public synchronized void settleOutputTokens(
            String runId, int reservedTokens, int actualCompletionTokens,
            boolean usageReported, boolean requestMayHaveBeenProcessed) {
        if (runId == null || runId.trim().isEmpty()) throw new IllegalArgumentException("runId");
        if (reservedTokens < 0 || actualCompletionTokens < 0) throw new IllegalArgumentException("token counts");
        final long now = System.currentTimeMillis();
        database.runInTransaction(() -> {
            AgentOSRunEntity current = requireRun(runId);
            current.tokenBudgetSpent = AgentOSRunBudgetPolicy.settleSpent(
                    current.tokenBudgetSpent, reservedTokens, actualCompletionTokens,
                    usageReported, requestMayHaveBeenProcessed);
            current.updatedAt = now;
            dao.updateRun(current);
            long remaining = AgentOSRunBudgetPolicy.remaining(current.tokenBudget, current.tokenBudgetSpent);
            appendEventInternal(runId, "", "MODEL_OUTPUT_TOKENS_SETTLED",
                    jsonPayload("reserved", String.valueOf(reservedTokens),
                            "actual", usageReported ? String.valueOf(actualCompletionTokens) : "unknown",
                            "usageReported", String.valueOf(usageReported),
                            "requestMayHaveBeenProcessed", String.valueOf(requestMayHaveBeenProcessed),
                            "spent", String.valueOf(current.tokenBudgetSpent),
                            "remaining", String.valueOf(remaining)), now);
        });
    }

    public synchronized long remainingOutputTokens(String runId) {
        AgentOSRunEntity current = dao.getRun(runId);
        return current == null ? 0L : AgentOSRunBudgetPolicy.remaining(current.tokenBudget, current.tokenBudgetSpent);
    }

    /** Stores a redacted, validated model/tool protocol transcript for WorkManager recovery. */
    public synchronized void saveConversationSnapshot(String runId, String conversationJson) {
        if (runId == null || runId.trim().isEmpty()) throw new IllegalArgumentException("runId");
        if (conversationJson == null || conversationJson.trim().isEmpty()) {
            throw new IllegalArgumentException("conversationJson");
        }
        String safe = SecretRedactor.redact(conversationJson, null);
        if (safe.length() > 512 * 1024) {
            throw new IllegalArgumentException("Agent conversation snapshot exceeds 512 KiB");
        }
        try {
            new JSONArray(safe);
        } catch (Exception invalidJson) {
            throw new IllegalArgumentException("Agent conversation snapshot is not valid JSON", invalidJson);
        }
        final long now = System.currentTimeMillis();
        database.runInTransaction(() -> {
            AgentOSRunEntity current = requireRun(runId);
            if (isFinished(parseStatus(current.status))) return;
            current.conversationJson = safe;
            current.updatedAt = now;
            dao.updateRun(current);
        });
    }

    public synchronized List<AgentOSRunEntity> getRunsForTask(String taskId) {
        return dao.getRunsForTask(taskId);
    }

    public synchronized List<AgentOSRunEntity> getRecentRuns(int limit) {
        return dao.getRecentRuns(Math.max(1, Math.min(100, limit)));
    }

    public synchronized AgentOSRunEntity transitionRun(String runId, RunStateMachine.Status next) {
        if (runId == null || runId.trim().isEmpty() || next == null) {
            throw new IllegalArgumentException("runId and next status are required");
        }
        final AgentOSRunEntity[] changed = new AgentOSRunEntity[1];
        final long now = System.currentTimeMillis();
        database.runInTransaction(() -> {
            AgentOSRunEntity current = requireRun(runId);
            RunStateMachine.Status previous = parseStatus(current.status);
            RunStateMachine.transition(previous, next);

            current.status = next.name();
            current.updatedAt = now;
            if (next == RunStateMachine.Status.RUNNING && current.startedAt == 0L) current.startedAt = now;
            if (isFinished(next)) current.finishedAt = now;
            dao.updateRun(current);

            appendEventInternal(runId, "", "RUN_STATUS_CHANGED",
                    jsonPayload("from", previous.name(), "to", next.name()), now);
            changed[0] = current;
        });
        return changed[0];
    }

    /**
     * Creates a step once per (runId, idempotencyKey). A retry with the same key
     * returns the original checkpoint rather than inserting a second side effect.
     */
    public synchronized AgentOSRunStepEntity beginStep(
            String runId, int stepIndex, String kind, String executorId,
            String idempotencyKey, String inputJson) {
        if (runId == null || runId.trim().isEmpty()) throw new IllegalArgumentException("runId");
        if (idempotencyKey == null || idempotencyKey.trim().isEmpty()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
        final long now = System.currentTimeMillis();
        final String safeInput = redactJson(inputJson, 16000);
        final AgentOSRunStepEntity[] result = new AgentOSRunStepEntity[1];

        database.runInTransaction(() -> {
            AgentOSRunEntity run = requireRun(runId);
            RunStateMachine.Status runStatus = parseStatus(run.status);
            if (runStatus != RunStateMachine.Status.PLANNING
                    && runStatus != RunStateMachine.Status.RUNNING) {
                throw new IllegalStateException("Cannot begin a step while run is " + runStatus);
            }

            AgentOSRunStepEntity existing = dao.getStepByIdempotencyKey(runId, idempotencyKey);
            if (existing != null) {
                if (existing.stepIndex != stepIndex || !existing.kind.equals(clean(kind))
                        || !existing.inputJson.equals(safeInput)) {
                    throw new IllegalStateException("Idempotency key was reused with different step input");
                }
                if ("PAUSED".equals(existing.status)) {
                    existing.status = "RUNNING";
                    existing.error = "";
                    existing.updatedAt = now;
                    existing.startedAt = now;
                    dao.updateStep(existing);
                    appendEventInternal(runId, existing.id, "STEP_RESUMED",
                            jsonPayload("index", String.valueOf(existing.stepIndex),
                                    "kind", existing.kind), now);
                }
                result[0] = existing;
                return;
            }

            AgentOSRunStepEntity step = new AgentOSRunStepEntity();
            step.id = UUID.randomUUID().toString();
            step.runId = runId;
            step.stepIndex = Math.max(0, stepIndex);
            step.kind = clean(kind);
            step.executorId = clean(executorId);
            step.status = "RUNNING";
            step.idempotencyKey = idempotencyKey;
            step.inputJson = safeInput;
            step.createdAt = now;
            step.updatedAt = now;
            step.startedAt = now;
            long row = dao.insertStep(step);
            AgentOSRunStepEntity saved = row == -1L
                    ? dao.getStepByIdempotencyKey(runId, idempotencyKey) : step;
            if (saved == null) throw new IllegalStateException("Step checkpoint could not be saved");
            appendEventInternal(runId, saved.id, "STEP_STARTED",
                    jsonPayload("index", String.valueOf(saved.stepIndex),
                            "kind", saved.kind, "executor", saved.executorId), now);
            result[0] = saved;
        });
        return result[0];
    }

    /** Mark an interrupted read-only tool call resumable instead of permanently failed. */
    public synchronized void pauseStep(String runId, String idempotencyKey, String reason) {
        final long now = System.currentTimeMillis();
        database.runInTransaction(() -> {
            AgentOSRunStepEntity step = dao.getStepByIdempotencyKey(runId, idempotencyKey);
            if (step == null || !"RUNNING".equals(step.status)) return;
            step.status = "PAUSED";
            step.error = redact(reason, 1000);
            step.updatedAt = now;
            dao.updateStep(step);
            appendEventInternal(runId, step.id, "STEP_PAUSED",
                    jsonPayload("reason", step.error), now);
        });
    }

    public synchronized AgentOSRunStepEntity completeStep(
            String runId, String idempotencyKey, String outputJson, String error) {
        final long now = System.currentTimeMillis();
        final AgentOSRunStepEntity[] changed = new AgentOSRunStepEntity[1];
        database.runInTransaction(() -> {
            AgentOSRunStepEntity step = dao.getStepByIdempotencyKey(runId, idempotencyKey);
            if (step == null) throw new IllegalArgumentException("Step checkpoint not found");
            if (!"RUNNING".equals(step.status)) {
                throw new IllegalStateException("Step is not running: " + step.status);
            }
            String safeError = redact(error, 4000);
            String safeOutput = redactJson(outputJson, 12000);
            step.status = safeError.isEmpty() ? "COMPLETED" : "FAILED";
            step.outputJson = safeOutput;
            step.error = safeError;
            step.updatedAt = now;
            step.finishedAt = now;
            dao.updateStep(step);
            appendEventInternal(runId, step.id,
                    safeError.isEmpty() ? "STEP_COMPLETED" : "STEP_FAILED",
                    safeError.isEmpty() ? safeOutput : safeError, now);
            changed[0] = step;
        });
        return changed[0];
    }

    public synchronized AgentOSRunEntity finishRun(
            String runId, RunStateMachine.Status terminalStatus, String result, String error) {
        if (terminalStatus == null || !isFinished(terminalStatus)) {
            throw new IllegalArgumentException("A terminal run status is required");
        }
        final AgentOSRunEntity[] changed = new AgentOSRunEntity[1];
        final long now = System.currentTimeMillis();
        database.runInTransaction(() -> {
            AgentOSRunEntity current = requireRun(runId);
            RunStateMachine.Status previous = parseStatus(current.status);
            RunStateMachine.transition(previous, terminalStatus);
            current.status = terminalStatus.name();
            current.result = redact(result, 24000);
            current.error = redact(error, 4000);
            current.updatedAt = now;
            current.finishedAt = now;
            dao.updateRun(current);
            appendEventInternal(runId, "", "RUN_FINISHED",
                    jsonPayload("status", terminalStatus.name(),
                            "hasResult", String.valueOf(!current.result.isEmpty()),
                            "hasError", String.valueOf(!current.error.isEmpty())), now);
            changed[0] = current;
        });
        return changed[0];
    }

    public synchronized AgentOSRunStepEntity getStep(String runId, String idempotencyKey) {
        return dao.getStepByIdempotencyKey(runId, idempotencyKey);
    }

    public synchronized List<AgentOSRunStepEntity> getSteps(String runId) {
        return dao.getStepsForRun(runId);
    }

    public synchronized void recordEvent(String runId, String stepId, String type, String payloadJson) {
        if (runId == null || runId.trim().isEmpty()) throw new IllegalArgumentException("runId");
        database.runInTransaction(() -> {
            requireRun(runId);
            appendEventInternal(runId, stepId, type, payloadJson, System.currentTimeMillis());
        });
    }

    public synchronized List<AgentOSRuntimeEventEntity> getEvents(String runId) {
        return dao.getEventsForRun(runId);
    }

    private AgentOSRunEntity requireRun(String runId) {
        AgentOSRunEntity run = dao.getRun(runId);
        if (run == null) throw new IllegalArgumentException("Run not found");
        return run;
    }

    private void appendEventInternal(String runId, String stepId, String type, String payload, long now) {
        AgentOSRuntimeEventEntity event = new AgentOSRuntimeEventEntity();
        event.runId = clean(runId);
        event.stepId = clean(stepId);
        event.eventType = clean(type);
        event.payloadJson = redactJson(payload, 12000);
        event.createdAt = now;
        dao.insertEvent(event);
    }

    private static RunStateMachine.Status parseStatus(String status) {
        try { return RunStateMachine.Status.valueOf(status); }
        catch (Exception invalid) { throw new IllegalStateException("Unknown persisted run status"); }
    }

    private static boolean isFinished(RunStateMachine.Status status) {
        return status == RunStateMachine.Status.COMPLETED
                || status == RunStateMachine.Status.FAILED
                || status == RunStateMachine.Status.CANCELLED
                || status == RunStateMachine.Status.TIMED_OUT
                || status == RunStateMachine.Status.INTERRUPTED;
    }

    private static String jsonPayload(String... nameValues) {
        JSONObject json = new JSONObject();
        try {
            for (int i = 0; i + 1 < nameValues.length; i += 2) {
                json.put(nameValues[i], nameValues[i + 1]);
            }
            return json.toString();
        } catch (Exception invalidPayload) {
            return "{}";
        }
    }

    private static String redactJson(String input, int limit) {
        String safe = redact(input, limit);
        return safe.isEmpty() ? "{}" : safe;
    }

    private static String redact(String input, int limit) {
        String safe = SecretRedactor.redact(input, null);
        if (safe.length() > limit) return safe.substring(0, limit) + "…[truncated]";
        return safe;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    @Override public void close() {
        if (ownsDatabase) database.close();
    }
}
