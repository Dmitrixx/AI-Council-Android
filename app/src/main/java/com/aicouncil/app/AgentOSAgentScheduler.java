package com.aicouncil.app;

import android.content.Context;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Data;

import org.json.JSONObject;

import com.aicouncil.app.runtime.AgentOSRunEntity;
import com.aicouncil.app.runtime.AgentOSRuntimeExecutor;
import com.aicouncil.app.runtime.AgentOSRuntimeRepository;
import com.aicouncil.app.runtime.RunStateMachine;
import com.aicouncil.app.ui.dashboard.AgentOSWorkspaceStore;

import java.util.concurrent.TimeUnit;

/** WorkManager bridge for user-started AgentOS single-agent runs. */
public final class AgentOSAgentScheduler {
    private static final String UNIQUE_PREFIX = "agentos-agent-run-";
    private static final String TAG = "agentos-background-agent";

    private AgentOSAgentScheduler() { }

    public static boolean enqueue(Context context, String runId) {
        if (context == null || runId == null || runId.trim().isEmpty()) return false;
        try {
            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build();
            Data input = new Data.Builder()
                    .putString(AgentOSAgentWorker.INPUT_RUN_ID, runId.trim())
                    .build();
            OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(AgentOSAgentWorker.class)
                    .setInputData(input)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                    .addTag(TAG)
                    .build();
            WorkManager.getInstance(context.getApplicationContext())
                    .enqueueUniqueWork(UNIQUE_PREFIX + runId.trim(), ExistingWorkPolicy.KEEP, request);
            return true;
        } catch (Exception schedulingFailure) {
            return false;
        }
    }

    /**
     * Pause active background Agent runs for one task. The legacy Council route is
     * intentionally excluded because it still runs in its compatibility Activity.
     */
    public static boolean pauseTask(Context context, String taskId) {
        if (context == null || taskId == null || taskId.trim().isEmpty()) return false;
        final Context app = context.getApplicationContext();
        final String id = taskId.trim();
        return AgentOSRuntimeExecutor.submit(() -> {
            AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(app);
            AgentOSRunEntity latestBackgroundRun = null;
            for (AgentOSRunEntity run : repository.getRunsForTask(id)) {
                if (!"multi_agent_review".equals(run.agentId)) {
                    latestBackgroundRun = run;
                    break;
                }
            }

            if (latestBackgroundRun == null) {
                // A task can be paused before it has ever been dispatched to a Worker.
                AgentOSWorkspaceStore.pauseAgentRun(app, id, "Paused from AgentOS Tasks");
                return;
            }

            RunStateMachine.Status status;
            try {
                status = RunStateMachine.Status.valueOf(latestBackgroundRun.status);
            } catch (Exception invalidState) {
                return;
            }

            if (status == RunStateMachine.Status.PAUSED) {
                AgentOSWorkspaceStore.pauseAgentRun(app, id, "Paused from AgentOS Tasks");
                return;
            }

            if (RunStateMachine.canTransition(status, RunStateMachine.Status.PAUSED)) {
                WorkManager.getInstance(app).cancelUniqueWork(UNIQUE_PREFIX + latestBackgroundRun.id);
                repository.transitionRun(latestBackgroundRun.id, RunStateMachine.Status.PAUSED);
                repository.recordEvent(latestBackgroundRun.id, "", "BACKGROUND_WORK_PAUSED",
                repository.recordEvent(latestBackgroundRun.id, "", "BACKGROUND_WORK_PAUSED",
                        jsonField("reason", "Paused from AgentOS Tasks"));
                AgentOSWorkspaceStore.pauseAgentRun(app, id, "Paused from AgentOS Tasks");
                return;
            }

            // The latest durable attempt is already terminal. Restore the authoritative status
            // rather than allowing a late UI pause click to overwrite a completed result.
            if (status == RunStateMachine.Status.COMPLETED) {
                AgentOSWorkspaceStore.updateTaskResult(app, id, "Completed", latestBackgroundRun.result);
            } else if (status == RunStateMachine.Status.FAILED
                    || status == RunStateMachine.Status.TIMED_OUT) {
                AgentOSWorkspaceStore.updateTaskResult(app, id, "Failed", latestBackgroundRun.error);
            } else if (status == RunStateMachine.Status.INTERRUPTED
                    || status == RunStateMachine.Status.CANCELLED) {
                AgentOSWorkspaceStore.updateTaskResult(app, id, "Paused", latestBackgroundRun.error);
            }
        });
    }

    /** Resume the latest paused background Agent run for one task, if one exists. */
    public static boolean resumeTask(Context context, String taskId) {
        if (context == null || taskId == null || taskId.trim().isEmpty()) return false;
        final Context app = context.getApplicationContext();
        final String id = taskId.trim();
        return AgentOSRuntimeExecutor.submit(() -> {
            AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(app);
            AgentOSRunEntity candidate = null;
            for (AgentOSRunEntity run : repository.getRunsForTask(id)) {
                if ("multi_agent_review".equals(run.agentId)
                        || !RunStateMachine.Status.PAUSED.name().equals(run.status)) continue;
                candidate = run;
                break;
            }
            if (candidate == null) {
                // Queue-only task: it was paused before a durable Worker Run existed.
                AgentOSWorkspaceStore.setTaskStatus(app, id, "Queued");
                return;
            }
            if (enqueue(app, candidate.id)) {
                AgentOSWorkspaceStore.queueAgentRun(app, id);
                repository.recordEvent(candidate.id, "", "BACKGROUND_WORK_RESUMED",
                        jsonField("source", "AgentOS Tasks"));
            }
        });
    }

    private static String jsonField(String key, String value) {
        JSONObject json = new JSONObject();
        try {
            json.put(key, value);
            return json.toString();
        } catch (Exception ignored) {
            return "{}";
        }
    }

    public static void cancel(Context context, String runId) {
        if (context == null || runId == null || runId.trim().isEmpty()) return;
        WorkManager.getInstance(context.getApplicationContext())
                .cancelUniqueWork(UNIQUE_PREFIX + runId.trim());
    }
}
