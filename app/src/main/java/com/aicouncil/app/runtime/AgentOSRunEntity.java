package com.aicouncil.app.runtime;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Durable snapshot of one AgentOS execution attempt. */
@Entity(tableName = "agentos_runs", indices = {
        @Index(value = {"task_id"}),
        @Index(value = {"status"}),
        @Index(value = {"parent_run_id"})
})
public final class AgentOSRunEntity {
    @PrimaryKey @NonNull public String id = "";
    @NonNull public String taskId = "";
    @NonNull public String parentRunId = "";
    @NonNull public String taskSnapshot = "";
    @NonNull public String agentId = "";
    @NonNull public String providerId = "";
    @NonNull public String modelId = "";
    @NonNull public String status = RunStateMachine.Status.QUEUED.name();
    @NonNull public String planJson = "{}";
    @NonNull public String result = "";
    @NonNull public String error = "";
    public int attempt = 1;
    public int maxSteps = 8;
    public long tokenBudget = 0L;
    public long createdAt = 0L;
    public long updatedAt = 0L;
    public long startedAt = 0L;
    public long finishedAt = 0L;

    public AgentOSRunEntity() { }
}
