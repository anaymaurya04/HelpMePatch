package com.helpmepatch.policy;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.ServiceState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VerdictMatrixTest {
    private static final ActionRegistry ACTIONS = mock(ActionRegistry.class);

    static {
        when(ACTIONS.enabledNames()).thenReturn(Set.of(
            "get_status", "get_metrics", "list_deploys", "correlate_changes",
            "get_shop_metrics", "rollback_shop", "deploy", "rollback", "scale",
            "post_status_update", "page_oncall"));
    }

    private final PolicyEngine policy = new PolicyEngine(
        new PolicyLoader(ACTIONS, new PredicateRegistry()), new PredicateRegistry());

    private PolicyDecision decide(VerdictCase c, Role role) {
        Action action = mock(Action.class);
        when(action.name()).thenReturn(c.action());
        when(action.riskTier(any())).thenReturn(c.risk());
        ServiceState state = new ServiceState("vm", c.service(), c.env(),
            "v1.0.5", 4, c.frozen(), new BigDecimal("0.0600"), Instant.now());
        return policy.decide(action, c.params(), state, role);
    }

    private static List<VerdictCase> cases() {
        return List.of(
            new VerdictCase("investigate", "get_status",
                Map.of("service", "payment-service", "env", "prod"),
                "payment-service", "prod", false, RiskTier.READ,
                "ALLOW", "ALLOW", "ALLOW"),
            new VerdictCase("rollback", "rollback",
                Map.of("service", "payment-service", "env", "prod", "targetVersion", "v1.0.4"),
                "payment-service", "prod", false, RiskTier.MEDIUM,
                "ALLOW", "ALLOW", "ALLOW"),
            new VerdictCase("deploy prod", "deploy",
                Map.of("service", "payment-service", "env", "prod", "targetVersion", "v2.1.0"),
                "payment-service", "prod", false, RiskTier.HIGH,
                "NEEDS_APPROVAL(release_lead)", "ALLOW", "ALLOW"),
            new VerdictCase("deploy staging", "deploy",
                Map.of("service", "payment-service", "env", "staging", "targetVersion", "v2.1.0"),
                "payment-service", "staging", false, RiskTier.LOW,
                "ALLOW", "ALLOW", "ALLOW"),
            new VerdictCase("frozen deploy", "deploy",
                Map.of("service", "auth-service", "env", "prod", "targetVersion", "v2.4.0"),
                "auth-service", "prod", true, RiskTier.HIGH,
                "DENY", "NEEDS_APPROVAL(admin)", "ALLOW"),
            new VerdictCase("scale 5", "scale",
                Map.of("service", "order-service", "env", "prod", "replicas", 5),
                "order-service", "prod", false, RiskTier.MEDIUM,
                "ALLOW", "ALLOW", "ALLOW"),
            new VerdictCase("scale 8", "scale",
                Map.of("service", "order-service", "env", "prod", "replicas", 8),
                "order-service", "prod", false, RiskTier.MEDIUM,
                "NEEDS_APPROVAL(release_lead)", "ALLOW", "ALLOW"),
            new VerdictCase("page on-call", "page_oncall",
                Map.of("service", "payment-service", "message", "paging on-call"),
                "payment-service", "prod", false, RiskTier.HIGH,
                "NEEDS_APPROVAL(release_lead)", "ALLOW", "ALLOW")
        );
    }

    static Stream<Arguments> cells() {
        return cases().stream().flatMap(c -> Stream.of(
            Arguments.of(c, Role.engineer, c.engineer()),
            Arguments.of(c, Role.release_lead, c.lead()),
            Arguments.of(c, Role.admin, c.admin())));
    }

    @ParameterizedTest(name = "{0} as {1} -> {2}")
    @MethodSource("cells")
    void verdict_matrix(VerdictCase c, Role role, String expected) {
        PolicyDecision decision = decide(c, role);
        assertThat(decision.display()).isEqualTo(expected);
        if (expected.equals("DENY")) {
            assertThat(decision.denyReason()).isNotBlank();
            assertThat(decision.suggestedAlternative()).isNotBlank();
        }
        if (expected.startsWith("NEEDS_APPROVAL")) {
            assertThat(decision.requiredRole()).isNotNull();
        }
    }

    @Test
    void freeze_does_not_block_rollback() {
        var c = new VerdictCase("rollback frozen", "rollback",
            Map.of("service", "auth-service", "env", "prod", "targetVersion", "v2.3.0"),
            "auth-service", "prod", true, RiskTier.MEDIUM,
            "ALLOW", "ALLOW", "ALLOW");
        for (Role role : Role.values()) {
            assertThat(decide(c, role).display()).isEqualTo("ALLOW");
        }
    }

    @Test
    void frozen_prod_deploy_matches_freeze_block_first() {
        var c = cases().stream().filter(x -> x.scenario().equals("frozen deploy"))
            .findFirst().orElseThrow();
        assertThat(decide(c, Role.engineer).ruleId()).isEqualTo("freeze-block");
    }

    @Test
    void unknown_action_has_no_policy_and_is_denied() {
        Action fake = mock(Action.class);
        when(fake.name()).thenReturn("set_flag");
        when(fake.riskTier(any())).thenReturn(RiskTier.HIGH);
        ServiceState state = new ServiceState("vm", "payment-service", "prod",
            "v1.0.5", 4, false, new BigDecimal("0.0600"), Instant.now());
        var decision = policy.decide(fake, Map.of("service", "payment-service"), state, Role.admin);
        assertThat(decision.display()).isEqualTo("DENY");
        assertThat(decision.ruleId()).isEqualTo("no-match");
    }
}
