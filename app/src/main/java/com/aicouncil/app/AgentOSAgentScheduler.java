package com.aicouncil.app;

import android.content.Context;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Data;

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

    public static void cancel(Context context, String runId) {
        if (context == null || runId == null || runId.trim().isEmpty()) return;
        WorkManager.getInstance(context.getApplicationContext())
                .cancelUniqueWork(UNIQUE_PREFIX + runId.trim());
    }
}
