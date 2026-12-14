package com.aicouncil.app.runtime;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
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
    @NonNull @ColumnInfo(name = "run_id") public String runId = "";
    @ColumnInfo(name = "step_index") public int stepIndex = 0;
    @NonNull public String kind = "";
    @NonNull @ColumnInfo(name = "executor_id") public String executorId = "";
    @NonNull public String status = "QUEUED";
    @NonNull @ColumnInfo(name = "idempotency_key") public String idempotencyKey = "";
    @NonNull @ColumnInfo(name = "input_json") public String inputJson = "{}";
    @NonNull @ColumnInfo(name = "output_json") public String outputJson = "";
    @NonNull public String error = "";
    @ColumnInfo(name = "created_at") public long createdAt = 0L;
    @ColumnInfo(name = "updated_at") public long updatedAt = 0L;
    @ColumnInfo(name = "started_at") public long startedAt = 0L;
    @ColumnInfo(name = "finished_at") public long finishedAt = 0L;

    public AgentOSRunStepEntity() { }
}
