package com.aicouncil.app.runtime;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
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
    @NonNull @ColumnInfo(name = "task_id") public String taskId = "";
    @NonNull @ColumnInfo(name = "parent_run_id") public String parentRunId = "";
    @NonNull @ColumnInfo(name = "task_snapshot") public String taskSnapshot = "";
    @NonNull @ColumnInfo(name = "agent_id") public String agentId = "";
    @NonNull @ColumnInfo(name = "provider_id") public String providerId = "";
    @NonNull @ColumnInfo(name = "model_id") public String modelId = "";
    @NonNull public String status = RunStateMachine.Status.QUEUED.name();
    @NonNull @ColumnInfo(name = "plan_json") public String planJson = "{}";
    @NonNull @ColumnInfo(name = "conversation_json", defaultValue = "''") public String conversationJson = "";
    @NonNull public String result = "";
    @NonNull public String error = "";
    public int attempt = 1;
    @ColumnInfo(name = "max_steps") public int maxSteps = 8;
    @ColumnInfo(name = "token_budget") public long tokenBudget = AgentOSRunBudgetPolicy.DEFAULT_TOTAL_OUTPUT_TOKENS;
    @ColumnInfo(name = "token_budget_spent", defaultValue = "0") public long tokenBudgetSpent = 0L;
    @ColumnInfo(name = "created_at") public long createdAt = 0L;
    @ColumnInfo(name = "updated_at") public long updatedAt = 0L;
    @ColumnInfo(name = "started_at") public long startedAt = 0L;
    @ColumnInfo(name = "finished_at") public long finishedAt = 0L;

    public AgentOSRunEntity() { }
}
