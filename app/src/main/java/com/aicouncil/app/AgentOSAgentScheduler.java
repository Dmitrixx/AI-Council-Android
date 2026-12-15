package com.aicouncil.app;

import android.content.Context;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Data;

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
            for (AgentOSRunEntity run : repository.getRunsForTask(id)) {
                if ("multi_agent_review".equals(run.agentId)) continue;
                RunStateMachine.Status status;
                try { status = RunStateMachine.Status.valueOf(run.status); }
                catch (Exception ignored) { continue; }
                if (status == RunStateMachine.Status.PAUSED
                        || !RunStateMachine.canTransition(status, RunStateMachine.Status.PAUSED)) continue;
                WorkManager.getInstance(app).cancelUniqueWork(UNIQUE_PREFIX + run.id);
                repository.transitionRun(run.id, RunStateMachine.Status.PAUSED);
                repository.recordEvent(run.id, "", "BACKGROUND_WORK_PAUSED",
                        "{\"reason\":\"Paused from AgentOS Tasks\"}");
            }
            AgentOSWorkspaceStore.pauseAgentRun(app, id, "Paused from AgentOS Tasks");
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
            if (candidate != null && enqueue(app, candidate.id)) {
                repository.recordEvent(candidate.id, "", "BACKGROUND_WORK_RESUMED",
                        "{\"source\":\"AgentOS Tasks\"}");
            }
        });
    }

    public static void cancel(Context context, String runId) {
        if (context == null || runId == null || runId.trim().isEmpty()) return;
        WorkManager.getInstance(context.getApplicationContext())
                .cancelUniqueWork(UNIQUE_PREFIX + runId.trim());
    }
}
