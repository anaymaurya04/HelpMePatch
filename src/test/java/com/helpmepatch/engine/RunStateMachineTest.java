package com.helpmepatch.engine;

import com.helpmepatch.domain.RunStatus;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RunStateMachineTest {
    private final RunStateMachine sm = new RunStateMachine();

    private static final Set<String> LEGAL = Set.of(
        "NEW->DENIED", "NEW->PLANNED", "NEW->AWAITING_APPROVAL",
        "PLANNED->DENIED", "PLANNED->AWAITING_APPROVAL", "PLANNED->RUNNING",
        "AWAITING_APPROVAL->APPROVED", "AWAITING_APPROVAL->CANCELLED",
        "APPROVED->RUNNING",
        "RUNNING->SUCCEEDED", "RUNNING->COMPENSATING", "RUNNING->ABORTED",
        "SUCCEEDED->COMPENSATING",
        "COMPENSATING->ROLLED_BACK", "COMPENSATING->COMPENSATION_FAILED");

    @Test
    void legal_transitions_pass() {
        assertThatCode(() -> sm.assertTransition(RunStatus.NEW, RunStatus.PLANNED))
            .doesNotThrowAnyException();
        assertThatCode(() -> sm.assertTransition(RunStatus.RUNNING, RunStatus.COMPENSATING))
            .doesNotThrowAnyException();
    }

    @Test
    void illegal_transitions_throw() {
        assertThatThrownBy(() -> sm.assertTransition(RunStatus.SUCCEEDED, RunStatus.RUNNING))
            .isInstanceOf(IllegalStateTransitionException.class)
            .hasMessageContaining("SUCCEEDED -> RUNNING");
        assertThatThrownBy(() -> sm.assertTransition(
            RunStatus.COMPENSATION_FAILED, RunStatus.ROLLED_BACK))
            .isInstanceOf(IllegalStateTransitionException.class);
    }

    @Test
    void every_pair_not_in_the_table_throws() {
        for (RunStatus from : RunStatus.values()) {
            for (RunStatus to : RunStatus.values()) {
                boolean legal = LEGAL.contains(from + "->" + to);
                assertThat(sm.canTransition(from, to)).isEqualTo(legal);
                if (!legal) {
                    assertThatThrownBy(() -> sm.assertTransition(from, to))
                        .isInstanceOf(IllegalStateTransitionException.class);
                }
            }
        }
    }
}
