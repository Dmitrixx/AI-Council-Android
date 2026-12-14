package com.aicouncil.app.runtime;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface AgentOSRuntimeDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertRun(AgentOSRunEntity run);

    @Update
    int updateRun(AgentOSRunEntity run);

    @Query("SELECT * FROM agentos_runs WHERE id = :runId LIMIT 1")
    AgentOSRunEntity getRun(String runId);

    @Query("SELECT * FROM agentos_runs WHERE task_id = :taskId ORDER BY created_at DESC")
    List<AgentOSRunEntity> getRunsForTask(String taskId);

    @Query("SELECT * FROM agentos_runs ORDER BY created_at DESC LIMIT :limit")
    List<AgentOSRunEntity> getRecentRuns(int limit);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertStep(AgentOSRunStepEntity step);

    @Update
    int updateStep(AgentOSRunStepEntity step);

    @Query("SELECT * FROM agentos_run_steps WHERE id = :stepId LIMIT 1")
    AgentOSRunStepEntity getStep(String stepId);

    @Query("SELECT * FROM agentos_run_steps WHERE run_id = :runId AND idempotency_key = :key LIMIT 1")
    AgentOSRunStepEntity getStepByIdempotencyKey(String runId, String key);

    @Query("SELECT * FROM agentos_run_steps WHERE run_id = :runId ORDER BY step_index ASC, created_at ASC")
    List<AgentOSRunStepEntity> getStepsForRun(String runId);

    @Insert
    long insertEvent(AgentOSRuntimeEventEntity event);

    @Query("SELECT * FROM agentos_runtime_events WHERE run_id = :runId ORDER BY sequence_id ASC")
    List<AgentOSRuntimeEventEntity> getEventsForRun(String runId);

    @Query("SELECT * FROM agentos_runtime_events ORDER BY sequence_id DESC LIMIT :limit")
    List<AgentOSRuntimeEventEntity> getRecentEvents(int limit);
}
