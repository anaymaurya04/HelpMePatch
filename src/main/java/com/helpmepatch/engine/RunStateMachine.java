package com.helpmepatch.engine;

import com.helpmepatch.domain.RunStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

@Component
public class RunStateMachine {
    private static final Map<RunStatus, Set<RunStatus>> TRANSITIONS = build();

    private static Map<RunStatus, Set<RunStatus>> build() {
        Map<RunStatus, Set<RunStatus>> map = new EnumMap<>(RunStatus.class);
        map.put(RunStatus.NEW, EnumSet.of(
            RunStatus.DENIED, RunStatus.PLANNED, RunStatus.AWAITING_APPROVAL));
        map.put(RunStatus.PLANNED, EnumSet.of(
            RunStatus.DENIED, RunStatus.AWAITING_APPROVAL, RunStatus.RUNNING));
        map.put(RunStatus.AWAITING_APPROVAL, EnumSet.of(
            RunStatus.APPROVED, RunStatus.CANCELLED));
        map.put(RunStatus.APPROVED, EnumSet.of(RunStatus.RUNNING));
        map.put(RunStatus.RUNNING, EnumSet.of(
            RunStatus.SUCCEEDED, RunStatus.COMPENSATING, RunStatus.ABORTED));
        map.put(RunStatus.SUCCEEDED, EnumSet.of(RunStatus.COMPENSATING));
        map.put(RunStatus.COMPENSATING, EnumSet.of(
            RunStatus.ROLLED_BACK, RunStatus.COMPENSATION_FAILED));
        return map;
    }

    public boolean canTransition(RunStatus from, RunStatus to) {
        return TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public void assertTransition(RunStatus from, RunStatus to) {
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException(from + " -> " + to);
        }
    }
}
