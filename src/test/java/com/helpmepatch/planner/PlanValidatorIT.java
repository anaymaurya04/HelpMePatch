package com.helpmepatch.planner;

import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlanValidatorIT extends PostgresIT {
    @Autowired PlanValidator validator;
    @Autowired FallbackPlanner fallback;
    @Autowired SnapshotBuilder snapshots;
    @Autowired SeedService seed;

    private String sid;
    private final PlanParser parser = new PlanParser();

    @BeforeEach
    void seedFleet() {
        sid = "pv-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
    }

    private PlanStep step(String action, Map<String, Object> params) {
        return new PlanStep(action, params);
    }

    private Map<String, Object> deployParams() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("service", "payment-service");
        params.put("env", "prod");
        params.put("targetVersion", "v2.1.0");
        return params;
    }

    private Map<String, Object> readParams() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("service", "payment-service");
        params.put("env", "prod");
        return params;
    }

    @Test
    void rejects_unknown_action() {
        assertThatThrownBy(() -> validator.validate(
            new Plan("x", List.of(step("drop_database", Map.of())), false, null), sid))
            .isInstanceOfSatisfying(PlanInvalidException.class,
                e -> assertThat(e.errors()).anyMatch(s -> s.contains("unknown action")));
    }

    @Test
    void rejects_unknown_field_verify() {
        String json = """
            {"explanation":"x","steps":[{"action":"deploy","params":{"service":"payment-service",
            "env":"prod","targetVersion":"v2.1.0"},"verify":"healthy"}],
            "clarification_needed":false,"clarification_question":null}
            """;
        assertThatThrownBy(() -> parser.parse(json))
            .isInstanceOf(PlanInvalidException.class);
    }

    @Test
    void rejects_unknown_version() {
        Map<String, Object> params = deployParams();
        params.put("targetVersion", "v9.9.9");
        assertThatThrownBy(() -> validator.validate(
            new Plan("x", List.of(step("deploy", params)), false, null), sid))
            .isInstanceOfSatisfying(PlanInvalidException.class,
                e -> assertThat(e.errors()).anyMatch(s -> s.contains("unknown version")));
    }

    @Test
    void rejects_more_than_six_steps() {
        List<PlanStep> steps = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            steps.add(step("get_status", readParams()));
        }
        assertThatThrownBy(() -> validator.validate(new Plan("x", steps, false, null), sid))
            .isInstanceOfSatisfying(PlanInvalidException.class,
                e -> assertThat(e.errors()).anyMatch(s -> s.contains("at most 6")));
    }

    @Test
    void rejects_non_compensable_not_last_but_allows_reads_after_it() {
        Map<String, Object> page = new LinkedHashMap<>();
        page.put("service", "payment-service");
        page.put("message", "payment down");

        Plan valid = new Plan("x", List.of(
            step("page_oncall", page), step("get_status", readParams())), false, null);
        assertThat(validator.validate(valid, sid)).isSameAs(valid);

        Plan invalid = new Plan("x", List.of(
            step("page_oncall", page), step("scale", Map.of(
                "service", "order-service", "env", "prod", "replicas", 5))), false, null);
        assertThatThrownBy(() -> validator.validate(invalid, sid))
            .isInstanceOfSatisfying(PlanInvalidException.class,
                e -> assertThat(e.errors()).anyMatch(s -> s.contains("last mutating")));
    }

    @Test
    void rejects_guard_expression() {
        String json = """
            {"explanation":"x","steps":[{"action":"rollback","params":{"service":"payment-service",
            "env":"prod"},"guard":"error_rate > 0.02"}],
            "clarification_needed":false,"clarification_question":null}
            """;
        assertThatThrownBy(() -> parser.parse(json))
            .isInstanceOf(PlanInvalidException.class);
    }

    @Test
    void rejects_extra_params() {
        Map<String, Object> params = deployParams();
        params.put("force", true);
        assertThatThrownBy(() -> validator.validate(
            new Plan("x", List.of(step("deploy", params)), false, null), sid))
            .isInstanceOfSatisfying(PlanInvalidException.class,
                e -> assertThat(e.errors()).anyMatch(s -> s.contains("unknown param force")));
    }

    @Test
    void accepts_the_three_demo_plans() {
        Plan investigation = new Plan("investigate", List.of(
            step("correlate_changes", readParams()),
            step("get_status", readParams()),
            step("get_metrics", readParams()),
            step("list_deploys", readParams())), false, null);
        assertThat(validator.validate(investigation, sid)).isSameAs(investigation);

        Map<String, Object> rollback = readParams();
        rollback.put("targetVersion", "v1.0.4");
        Plan rollbackPlan = new Plan("rollback", List.of(
            step("rollback", rollback),
            step("post_status_update", Map.of(
                "message", "rolled back", "severity", "INFO"))), false, null);
        assertThat(validator.validate(rollbackPlan, sid)).isSameAs(rollbackPlan);

        Plan deploy = new Plan("deploy", List.of(step("deploy", deployParams())), false, null);
        assertThat(validator.validate(deploy, sid)).isSameAs(deploy);
    }

    @Test
    void promotion_preflight_plan_passes_real_validation() {
        PlanProposal proposal = fallback.plan(
            "promote payment v2.1.0 from staging to production, after checking prerequisites",
            snapshots.build(sid), sid);

        assertThat(proposal.clarificationNeeded()).isFalse();
        assertThat(proposal.plan().steps()).extracting(PlanStep::action)
            .containsExactly("correlate_changes", "get_status", "get_metrics",
                "list_deploys", "deploy");
        assertThat(proposal.plan().steps().subList(0, 4)).allSatisfy(step ->
            assertThat(step.params()).containsEntry("env", "staging"));
        assertThat(proposal.plan().steps().get(4).params())
            .containsEntry("env", "prod")
            .containsEntry("targetVersion", "v2.1.0");
    }

    @Test
    void accepts_a_rollback_without_a_target_for_the_resolver() {
        Plan rollback = new Plan("rollback", List.of(step("rollback", readParams())), false, null);
        assertThat(validator.validate(rollback, sid)).isSameAs(rollback);
    }

    @Test
    void rejects_a_guard_out_of_range() {
        Plan plan = new Plan("x", List.of(new PlanStep("get_status", readParams(),
            new PlanGuard("error_rate", "GT", new BigDecimal("2.0")))), false, null);
        assertThatThrownBy(() -> validator.validate(plan, sid))
            .isInstanceOfSatisfying(PlanInvalidException.class,
                e -> assertThat(e.errors()).anyMatch(s -> s.contains("between 0 and 1")));
    }
}
