package com.aicouncil.app.runtime;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Append-only trace event. Payload is redacted before it is persisted. */
@Entity(tableName = "agentos_runtime_events", indices = {
        @Index(value = {"run_id", "sequence_id"}),
        @Index(value = {"created_at"})
})
public final class AgentOSRuntimeEventEntity {
    @PrimaryKey(autoGenerate = true) public long sequenceId = 0L;
    @NonNull public String runId = "";
    @NonNull public String stepId = "";
    @NonNull public String eventType = "";
    @NonNull public String payloadJson = "{}";
    public long createdAt = 0L;

    public AgentOSRuntimeEventEntity() { }
}
