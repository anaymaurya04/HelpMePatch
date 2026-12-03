package com.helpmepatch.planner;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FallbackPlannerTest {
    private final PlannerSnapshot snapshot = new PlannerSnapshot(List.of(
        new PlannerSnapshot.ServiceSnapshot("payment-service", "prod", "v1.0.5", "v1.0.4",
            4, false, new BigDecimal("0.0600"),
            List.of(new PlannerSnapshot.VersionInfo("v1.0.4", true),
                new PlannerSnapshot.VersionInfo("v1.0.5", false),
                new PlannerSnapshot.VersionInfo("v2.1.0", true))),
        new PlannerSnapshot.ServiceSnapshot("payment-service", "staging", "v2.1.0", null,
            1, false, new BigDecimal("0.0030"),
            List.of(new PlannerSnapshot.VersionInfo("v2.1.0", true))),
        new PlannerSnapshot.ServiceSnapshot("order-service", "prod", "v3.0.2", "v3.0.1",
            3, false, new BigDecimal("0.0030"),
            List.of(new PlannerSnapshot.VersionInfo("v3.0.1", true),
                new PlannerSnapshot.VersionInfo("v3.0.2", true)))
    ), "hash");

    private FallbackPlanner planner(PlanValidator validator) {
        return new FallbackPlanner(validator);
    }

    private PlanValidator acceptingValidator() {
        PlanValidator validator = mock(PlanValidator.class);
        when(validator.validate(any(), anyString())).thenAnswer(i -> i.getArgument(0));
        return validator;
    }

    @Test
    void rollback_short_name_defaults_to_prod_and_last_healthy() {
        PlanProposal proposal = planner(acceptingValidator())
            .plan("roll back payment", snapshot, "s1");

        assertThat(proposal.clarificationNeeded()).isFalse();
        assertThat(proposal.plan().steps()).hasSize(1);
        PlanStep step = proposal.plan().steps().get(0);
        assertThat(step.action()).isEqualTo("rollback");
        assertThat(step.params()).containsEntry("service", "payment-service")
            .containsEntry("env", "prod").containsEntry("targetVersion", "v1.0.4");
    }

    @Test
    void investigate_and_rollback_produces_reads_then_rollback() {
        PlanProposal proposal = planner(acceptingValidator()).plan(
            "payment-service is throwing 500s in prod. Investigate and roll back to the last healthy version.",
            snapshot, "s1");

        assertThat(proposal.plan().steps()).hasSize(5);
        assertThat(proposal.plan().steps()).extracting(PlanStep::action)
            .containsExactly("correlate_changes", "get_status", "get_metrics",
                "list_deploys", "rollback");
        assertThat(proposal.plan().steps().get(4).params())
            .containsEntry("targetVersion", "v1.0.4");
        assertThat(proposal.plan().steps().get(4).guard()).isNull();
    }

    @Test
    void preflight_request_for_known_staging_release_builds_read_only_plan() {
        PlanProposal proposal = planner(acceptingValidator()).plan(
            "there is a payment version 2.1.0 in staging, check for pre-requisites "
                + "and build the safe implementation plan",
            snapshot, "s1");

        assertThat(proposal.clarificationNeeded()).isFalse();
        assertThat(proposal.plan().steps()).extracting(PlanStep::action)
            .containsExactly("correlate_changes", "get_status", "get_metrics", "list_deploys");
        assertThat(proposal.plan().steps()).allSatisfy(step ->
            assertThat(step.params()).containsEntry("service", "payment-service")
                .containsEntry("env", "staging"));
    }

    @Test
    void promotion_checks_source_then_deploys_to_explicit_destination() {
        PlanProposal proposal = planner(acceptingValidator()).plan(
            "promote payment v2.1.0 from staging to production, after checking prerequisites",
            snapshot, "s1");

        assertThat(proposal.clarificationNeeded()).isFalse();
        assertThat(proposal.plan().steps()).extracting(PlanStep::action)
            .containsExactly("correlate_changes", "get_status", "get_metrics",
                "list_deploys", "deploy");
        assertThat(proposal.plan().steps().subList(0, 4)).allSatisfy(step ->
            assertThat(step.params()).containsEntry("env", "staging"));
        assertThat(proposal.plan().steps().get(4).params())
            .containsEntry("service", "payment-service")
            .containsEntry("env", "prod")
            .containsEntry("targetVersion", "v2.1.0");
    }

    @Test
    void promotion_without_destination_requests_only_destination() {
        PlanProposal proposal = planner(acceptingValidator()).plan(
            "promote payment v2.1.0 from staging after checking prerequisites",
            snapshot, "s1");

        assertThat(proposal.clarificationNeeded()).isTrue();
        assertThat(proposal.clarificationQuestion()).containsIgnoringCase("destination");
    }

    @Test
    void conditional_rollback_gets_a_guard() {
        PlanProposal proposal = planner(acceptingValidator()).plan(
            "roll back payment if the error rate is above 2%", snapshot, "s1");
        assertThat(proposal.plan().steps().get(4).guard())
            .isEqualTo(new PlanGuard("error_rate", "GT", new BigDecimal("0.02")));
    }

    @Test
    void deploy_short_name_with_version() {
        PlanProposal proposal = planner(acceptingValidator())
            .plan("deploy payment v2.1.0", snapshot, "s1");

        PlanStep step = proposal.plan().steps().get(0);
        assertThat(step.action()).isEqualTo("deploy");
        assertThat(step.params()).containsEntry("service", "payment-service")
            .containsEntry("env", "prod").containsEntry("targetVersion", "v2.1.0");
    }

    @Test
    void scale_parses_the_number() {
        PlanProposal proposal = planner(acceptingValidator())
            .plan("scale order to 5", snapshot, "s1");

        PlanStep step = proposal.plan().steps().get(0);
        assertThat(step.action()).isEqualTo("scale");
        assertThat(step.params()).containsEntry("service", "order-service")
            .containsEntry("replicas", 5);
    }

    @Test
    void ambiguous_service_asks_for_clarification() {
        PlanProposal proposal = planner(acceptingValidator())
            .plan("deploy payment and order to prod", snapshot, "s1");

        assertThat(proposal.clarificationNeeded()).isTrue();
        assertThat(proposal.plan().steps()).isEmpty();
        assertThat(proposal.clarificationQuestion()).isNotBlank();
    }

    @Test
    void unknown_intent_asks_for_clarification() {
        PlanProposal proposal = planner(acceptingValidator())
            .plan("fix it", snapshot, "s1");

        assertThat(proposal.clarificationNeeded()).isTrue();
        assertThat(proposal.plan().steps()).isEmpty();
    }

    @Test
    void fallback_plan_is_validated() {
        PlanValidator validator = acceptingValidator();
        planner(validator).plan("scale order to 5", snapshot, "s1");
        org.mockito.Mockito.verify(validator).validate(any(), org.mockito.ArgumentMatchers.eq("s1"));
    }

    @Test
    void server_side_disabled_is_not_relevant_to_fallback_planner() {
        assertThat(planner(acceptingValidator()).plan("status update: payment recovered",
            snapshot, "s1").plan().steps().get(0).action()).isEqualTo("post_status_update");
    }
}
