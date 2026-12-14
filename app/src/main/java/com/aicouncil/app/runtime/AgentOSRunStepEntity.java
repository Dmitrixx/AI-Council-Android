package com.aicouncil.app.runtime;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Durable checkpoint for a tool call, planner decision or agent subtask. */
@Entity(tableName = "agentos_run_steps", indices = {
        @Index(value = {"run_id", "step_index"}),
        @Index(value = {"run_id", "idempotency_key"}, unique = true)
})
public final class AgentOSRunStepEntity {
    @PrimaryKey @NonNull public String id = "";
    @NonNull public String runId = "";
    public int stepIndex = 0;
    @NonNull public String kind = "";
    @NonNull public String executorId = "";
    @NonNull public String status = "QUEUED";
    @NonNull public String idempotencyKey = "";
    @NonNull public String inputJson = "{}";
    @NonNull public String outputJson = "";
    @NonNull public String error = "";
    public long createdAt = 0L;
    public long updatedAt = 0L;
    public long startedAt = 0L;
    public long finishedAt = 0L;

    public AgentOSRunStepEntity() { }
}
