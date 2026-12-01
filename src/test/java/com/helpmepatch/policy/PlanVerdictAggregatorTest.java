package com.helpmepatch.policy;

import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.VerdictType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlanVerdictAggregatorTest {
    private final PlanVerdictAggregator aggregator = new PlanVerdictAggregator();

    private static PolicyDecision allow() {
        return new PolicyDecision(VerdictType.ALLOW, null, "r", null, null);
    }

    private static PolicyDecision approval(Role role) {
        return new PolicyDecision(VerdictType.NEEDS_APPROVAL, role, "r", null, null);
    }

    private static PolicyDecision deny() {
        return new PolicyDecision(VerdictType.DENY, null, "r", "no", "ask");
    }

    @Test
    void deny_beats_everything() {
        var verdict = aggregator.aggregate(List.of(
            allow(), approval(Role.admin), deny()));
        assertThat(verdict.overall()).isEqualTo(VerdictType.DENY);
        assertThat(verdict.requiredRole()).isNull();
        assertThat(verdict.steps()).hasSize(3);
    }

    @Test
    void highest_approval_role_wins() {
        var verdict = aggregator.aggregate(List.of(
            approval(Role.release_lead), approval(Role.admin)));
        assertThat(verdict.overall()).isEqualTo(VerdictType.NEEDS_APPROVAL);
        assertThat(verdict.requiredRole()).isEqualTo(Role.admin);
    }

    @Test
    void all_allow_is_allow() {
        var verdict = aggregator.aggregate(List.of(allow(), allow()));
        assertThat(verdict.overall()).isEqualTo(VerdictType.ALLOW);
        assertThat(verdict.requiredRole()).isNull();
    }

    @Test
    void empty_plan_is_allow() {
        var verdict = aggregator.aggregate(List.of());
        assertThat(verdict.overall()).isEqualTo(VerdictType.ALLOW);
        assertThat(verdict.steps()).isEmpty();
    }
}
