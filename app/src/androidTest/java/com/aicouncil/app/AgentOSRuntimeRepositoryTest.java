package com.aicouncil.app;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.aicouncil.app.runtime.AgentOSRunEntity;
import com.aicouncil.app.runtime.AgentOSRunStepEntity;
import com.aicouncil.app.runtime.AgentOSRuntimeRepository;
import com.aicouncil.app.runtime.RunStateMachine;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AgentOSRuntimeRepositoryTest {
    @Test
    public void runStepsAndEventsSurviveRepositoryReopen() {
        Context context = ApplicationProvider.getApplicationContext();
        String dbName = "agentos-runtime-persistence-test.db";
        context.deleteDatabase(dbName);

        AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(context, dbName);
        AgentOSRunEntity run = repository.createRun(
                "task-123",
                "{\"goal\":\"research\",\"api_key\":\"sk-1234567890123456\"}",
                "",
                "research",
                "provider-0",
                "test-model",
                "{\"steps\":[\"search\",\"review\"]}",
                8,
                12000L);

        assertEquals(RunStateMachine.Status.QUEUED.name(), run.status);
        assertFalse(run.taskSnapshot.contains("sk-1234567890123456"));
        assertTrue(run.taskSnapshot.contains("[секрет скрыт]"));

        repository.transitionRun(run.id, RunStateMachine.Status.PLANNING);
        repository.transitionRun(run.id, RunStateMachine.Status.RUNNING);

        AgentOSRunStepEntity first = repository.beginStep(
                run.id, 0, "TOOL", "web_search", "search-1",
                "{\"query\":\"AgentOS architecture\"}");
        AgentOSRunStepEntity duplicate = repository.beginStep(
                run.id, 0, "TOOL", "web_search", "search-1",
                "{\"query\":\"AgentOS architecture\"}");
        assertEquals(first.id, duplicate.id);

        AgentOSRunStepEntity done = repository.completeStep(
                run.id, "search-1",
                "{\"api_key\":\"sk-1234567890123456\",\"result\":\"ok\"}", "");
        assertEquals("COMPLETED", done.status);
        assertFalse(done.outputJson.contains("sk-1234567890123456"));

        repository.transitionRun(run.id, RunStateMachine.Status.COMPLETED);
        assertEquals(1, repository.getSteps(run.id).size());
        assertTrue(repository.getEvents(run.id).size() >= 5);
        repository.close();

        AgentOSRuntimeRepository reopened = new AgentOSRuntimeRepository(context, dbName);
        AgentOSRunEntity persisted = reopened.getRun(run.id);
        assertNotNull(persisted);
        assertEquals(RunStateMachine.Status.COMPLETED.name(), persisted.status);
        assertEquals(1, reopened.getSteps(run.id).size());
        assertEquals("COMPLETED", reopened.getStep(run.id, "search-1").status);
        assertTrue(reopened.getEvents(run.id).size() >= 5);
        reopened.close();
        context.deleteDatabase(dbName);
    }

    @Test
    public void conversationSnapshotSurvivesRepositoryReopen() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String dbName = "agentos-runtime-conversation-test.db";
        context.deleteDatabase(dbName);

        AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(context, dbName);
        AgentOSRunEntity run = repository.createRun(
                "task-conversation", "Conversation snapshot test", "", "research", "", "", "{}", 8, 0L);
        String transcript = "[{\"role\":\"system\",\"content\":\"system\"},"
                + "{\"role\":\"user\",\"content\":\"task\"},"
                + "{\"role\":\"assistant\",\"content\":\"done\"}]";
        repository.saveConversationSnapshot(run.id, transcript);
        repository.close();

        AgentOSRuntimeRepository reopened = new AgentOSRuntimeRepository(context, dbName);
        AgentOSRunEntity persisted = reopened.getRun(run.id);
        assertNotNull(persisted);
        assertEquals(transcript, persisted.conversationJson);
        reopened.close();
        context.deleteDatabase(dbName);
    }

    @Test
    public void terminalResultAndErrorArePersistedAndCannotBeOverwritten() {
        Context context = ApplicationProvider.getApplicationContext();
        String dbName = "agentos-runtime-terminal-test.db";
        context.deleteDatabase(dbName);

        AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(context, dbName);
        AgentOSRunEntity run = repository.createRun(
                "task-terminal", "Terminal state test", "", "general", "", "", "{}", 4, 0L);
        repository.transitionRun(run.id, RunStateMachine.Status.PLANNING);
        repository.transitionRun(run.id, RunStateMachine.Status.RUNNING);
        AgentOSRunEntity failed = repository.finishRun(
                run.id, RunStateMachine.Status.FAILED, "partial result", "provider unavailable");
        assertEquals(RunStateMachine.Status.FAILED.name(), failed.status);
        assertEquals("partial result", failed.result);
        assertEquals("provider unavailable", failed.error);
        assertTrue(failed.finishedAt > 0L);

        try {
            repository.finishRun(run.id, RunStateMachine.Status.COMPLETED, "overwritten", "");
            fail("A terminal run must not be overwritten");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("Illegal AgentOS run transition"));
        }
        assertEquals("partial result", repository.getRun(run.id).result);
        repository.close();
        context.deleteDatabase(dbName);
    }

    @Test
    public void pausedToolCheckpointCanResumeWithSameIdempotencyKey() {
        Context context = ApplicationProvider.getApplicationContext();
        String dbName = "agentos-runtime-step-resume-test.db";
        context.deleteDatabase(dbName);

        AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(context, dbName);
        AgentOSRunEntity run = repository.createRun(
                "task-step-resume", "Step resume test", "", "general", "", "", "{}", 4, 0L);
        repository.transitionRun(run.id, RunStateMachine.Status.PLANNING);
        repository.transitionRun(run.id, RunStateMachine.Status.RUNNING);

        AgentOSRunStepEntity first = repository.beginStep(
                run.id, 1, "READ_ONLY_TOOL", "web_search", "stable-step-key", "{\"query\":\"same\"}");
        repository.pauseStep(run.id, "stable-step-key", "worker stopped");
        assertEquals("PAUSED", repository.getStep(run.id, "stable-step-key").status);

        AgentOSRunStepEntity resumed = repository.beginStep(
                run.id, 1, "READ_ONLY_TOOL", "web_search", "stable-step-key", "{\"query\":\"same\"}");
        assertEquals(first.id, resumed.id);
        assertEquals("RUNNING", resumed.status);
        repository.completeStep(run.id, "stable-step-key", "{\"text\":\"cached result\"}", "");
        assertEquals("COMPLETED", repository.getStep(run.id, "stable-step-key").status);

        repository.close();
        context.deleteDatabase(dbName);
    }

    @Test
    public void waitingApprovalCannotStartAnotherToolStep() {
        Context context = ApplicationProvider.getApplicationContext();
        String dbName = "agentos-runtime-approval-test.db";
        context.deleteDatabase(dbName);

        AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(context, dbName);
        AgentOSRunEntity run = repository.createRun(
                "task-approval", "Approval test", "", "general", "", "", "{}", 4, 0L);
        repository.transitionRun(run.id, RunStateMachine.Status.PLANNING);
        repository.transitionRun(run.id, RunStateMachine.Status.RUNNING);
        repository.transitionRun(run.id, RunStateMachine.Status.WAITING_APPROVAL);

        try {
            repository.beginStep(run.id, 1, "TOOL", "delete_file", "delete-1", "{}");
            fail("A tool must not start while approval is pending");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("Cannot begin a step"));
        } finally {
            repository.close();
            context.deleteDatabase(dbName);
        }
    }

    @Test
    public void sameIdempotencyKeyCannotBeReusedForDifferentInput() {
        Context context = ApplicationProvider.getApplicationContext();
        String dbName = "agentos-runtime-idempotency-test.db";
        context.deleteDatabase(dbName);

        AgentOSRuntimeRepository repository = new AgentOSRuntimeRepository(context, dbName);
        AgentOSRunEntity run = repository.createRun(
                "task-idempotency", "Idempotency test", "", "general", "", "", "{}", 4, 0L);
        repository.transitionRun(run.id, RunStateMachine.Status.PLANNING);
        repository.transitionRun(run.id, RunStateMachine.Status.RUNNING);
        repository.beginStep(run.id, 0, "TOOL", "web_search", "same-key", "{\"query\":\"first\"}");

        try {
            repository.beginStep(run.id, 0, "TOOL", "web_search", "same-key", "{\"query\":\"different\"}");
            fail("Idempotency key must not be reused with different input");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("Idempotency key"));
        } finally {
            repository.close();
            context.deleteDatabase(dbName);
        }
    }
}
