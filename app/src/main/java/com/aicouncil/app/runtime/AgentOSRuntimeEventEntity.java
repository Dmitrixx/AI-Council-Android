package com.aicouncil.app.runtime;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Append-only trace event. Payload is redacted before it is persisted. */
@Entity(tableName = "agentos_runtime_events", indices = {
        @Index(value = {"run_id", "sequence_id"}),
        @Index(value = {"created_at"})
})
public final class AgentOSRuntimeEventEntity {
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "sequence_id") public long sequenceId = 0L;
    @NonNull @ColumnInfo(name = "run_id") public String runId = "";
    @NonNull @ColumnInfo(name = "step_id") public String stepId = "";
    @NonNull @ColumnInfo(name = "event_type") public String eventType = "";
    @NonNull @ColumnInfo(name = "payload_json") public String payloadJson = "{}";
    @ColumnInfo(name = "created_at") public long createdAt = 0L;

    public AgentOSRuntimeEventEntity() { }
}
