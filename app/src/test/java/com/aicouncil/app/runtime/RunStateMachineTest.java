package com.aicouncil.app.runtime;

import org.junit.Test;

import static org.junit.Assert.*;

public class RunStateMachineTest {
    @Test
    public void normalRunCanReachCompleted() {
        assertEquals(RunStateMachine.Status.PLANNING,
                RunStateMachine.transition(RunStateMachine.Status.QUEUED, RunStateMachine.Status.PLANNING));
        assertEquals(RunStateMachine.Status.RUNNING,
                RunStateMachine.transition(RunStateMachine.Status.PLANNING, RunStateMachine.Status.RUNNING));
        assertEquals(RunStateMachine.Status.COMPLETED,
                RunStateMachine.transition(RunStateMachine.Status.RUNNING, RunStateMachine.Status.COMPLETED));
    }

    @Test
    public void approvalAndPauseCanResume() {
        assertTrue(RunStateMachine.canTransition(RunStateMachine.Status.RUNNING,
                RunStateMachine.Status.WAITING_APPROVAL));
        assertTrue(RunStateMachine.canTransition(RunStateMachine.Status.WAITING_APPROVAL,
                RunStateMachine.Status.RUNNING));
        assertTrue(RunStateMachine.canTransition(RunStateMachine.Status.RUNNING,
                RunStateMachine.Status.PAUSED));
        assertTrue(RunStateMachine.canTransition(RunStateMachine.Status.PAUSED,
                RunStateMachine.Status.QUEUED));
    }

    @Test
    public void interruptedAndFailedRunsRequireExplicitRetry() {
        assertEquals(RunStateMachine.Status.QUEUED,
                RunStateMachine.retry(RunStateMachine.Status.INTERRUPTED));
        assertEquals(RunStateMachine.Status.QUEUED,
                RunStateMachine.retry(RunStateMachine.Status.FAILED));
        assertEquals(RunStateMachine.Status.QUEUED,
                RunStateMachine.retry(RunStateMachine.Status.TIMED_OUT));
        assertFalse(RunStateMachine.canTransition(RunStateMachine.Status.FAILED,
                RunStateMachine.Status.RUNNING));
    }

    @Test
    public void terminalRunsCannotBeMutatedInPlace() {
        for (RunStateMachine.Status status : new RunStateMachine.Status[]{
                RunStateMachine.Status.COMPLETED,
                RunStateMachine.Status.FAILED,
                RunStateMachine.Status.CANCELLED,
                RunStateMachine.Status.INTERRUPTED,
                RunStateMachine.Status.TIMED_OUT}) {
            assertTrue(RunStateMachine.isTerminal(status));
            assertFalse(RunStateMachine.canTransition(status, RunStateMachine.Status.RUNNING));
        }
    }

    @Test
    public void activeStatesAreExplicitAndNullsAreRejected() {
        assertTrue(RunStateMachine.isActive(RunStateMachine.Status.PLANNING));
        assertTrue(RunStateMachine.isActive(RunStateMachine.Status.RUNNING));
        assertTrue(RunStateMachine.isActive(RunStateMachine.Status.WAITING_APPROVAL));
        assertFalse(RunStateMachine.isActive(RunStateMachine.Status.PAUSED));
        assertFalse(RunStateMachine.canTransition(null, RunStateMachine.Status.RUNNING));
        assertThrows(IllegalArgumentException.class,
                () -> RunStateMachine.transition(null, RunStateMachine.Status.RUNNING));
    }

    @Test
    public void invalidBackwardTransitionIsRejected() {
        assertFalse(RunStateMachine.canTransition(RunStateMachine.Status.COMPLETED,
                RunStateMachine.Status.PLANNING));
        assertThrows(IllegalStateException.class,
                () -> RunStateMachine.transition(RunStateMachine.Status.RUNNING,
                        RunStateMachine.Status.QUEUED));
    }

    @Test
    public void approvalCannotBeSilentlySkippedToCompletion() {
        assertFalse(RunStateMachine.canTransition(RunStateMachine.Status.WAITING_APPROVAL,
                RunStateMachine.Status.COMPLETED));
    }
}
