package com.aicouncil.app.runtime;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Validates durable AgentOS run-state transitions.
 *
 * This class is deliberately Android- and persistence-independent so the same
 * rules can be used by the scheduler, workers, UI and recovery code.
 */
public final class RunStateMachine {
    public enum Status {
        QUEUED,
        PLANNING,
        RUNNING,
        WAITING_APPROVAL,
        PAUSED,
        COMPLETED,
        FAILED,
        CANCELLED,
        INTERRUPTED,
        NEEDS_ATTENTION,
        TIMED_OUT
    }

    private static final Map<Status, Set<Status>> TRANSITIONS = buildTransitions();

    private RunStateMachine() { }

    public static boolean canTransition(Status from, Status to) {
        if (from == null || to == null) return false;
        Set<Status> allowed = TRANSITIONS.get(from);
        return allowed != null && allowed.contains(to);
    }

    public static Status transition(Status from, Status to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("Run status must not be null");
        }
        if (!canTransition(from, to)) {
            throw new IllegalStateException("Illegal AgentOS run transition: " + from + " -> " + to);
        }
        return to;
    }

    /** Retry always creates a fresh queued attempt; it never resumes an old step implicitly. */
    public static Status retry(Status current) {
        if (current != Status.FAILED
                && current != Status.CANCELLED
                && current != Status.INTERRUPTED
                && current != Status.TIMED_OUT) {
            throw new IllegalStateException("Run cannot be retried from status: " + current);
        }
        return Status.QUEUED;
    }

    public static boolean isActive(Status status) {
        return status == Status.PLANNING
                || status == Status.RUNNING
                || status == Status.WAITING_APPROVAL;
    }

    public static boolean isTerminal(Status status) {
        return status == Status.COMPLETED
                || status == Status.FAILED
                || status == Status.CANCELLED
                || status == Status.INTERRUPTED
                || status == Status.TIMED_OUT;
    }

    private static Map<Status, Set<Status>> buildTransitions() {
        Map<Status, Set<Status>> map = new EnumMap<>(Status.class);
        map.put(Status.QUEUED, EnumSet.of(
                Status.PLANNING, Status.PAUSED, Status.CANCELLED));
        map.put(Status.PLANNING, EnumSet.of(
                Status.RUNNING, Status.WAITING_APPROVAL, Status.PAUSED,
                Status.FAILED, Status.CANCELLED, Status.INTERRUPTED,
                Status.NEEDS_ATTENTION, Status.TIMED_OUT));
        map.put(Status.RUNNING, EnumSet.of(
                Status.PLANNING, Status.WAITING_APPROVAL, Status.PAUSED,
                Status.COMPLETED, Status.FAILED, Status.CANCELLED,
                Status.INTERRUPTED, Status.NEEDS_ATTENTION, Status.TIMED_OUT));
        map.put(Status.WAITING_APPROVAL, EnumSet.of(
                Status.RUNNING, Status.PAUSED, Status.CANCELLED,
                Status.INTERRUPTED, Status.NEEDS_ATTENTION, Status.TIMED_OUT));
        map.put(Status.PAUSED, EnumSet.of(
                Status.QUEUED, Status.RUNNING, Status.CANCELLED));
        map.put(Status.INTERRUPTED, EnumSet.of(
                Status.QUEUED, Status.CANCELLED));
        map.put(Status.NEEDS_ATTENTION, EnumSet.of(
                Status.RUNNING, Status.PAUSED, Status.FAILED,
                Status.CANCELLED, Status.TIMED_OUT));
        map.put(Status.FAILED, EnumSet.noneOf(Status.class));
        map.put(Status.CANCELLED, EnumSet.noneOf(Status.class));
        map.put(Status.TIMED_OUT, EnumSet.noneOf(Status.class));
        map.put(Status.COMPLETED, EnumSet.noneOf(Status.class));
        return map;
    }
}
