package com.aicouncil.app.runtime;

import android.content.Context;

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
        run.tokenBudget = Math.max(0L, tokenBudget);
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
