package com.helpmepatch.planner;

import com.helpmepatch.shop.ShopMetrics;
import com.helpmepatch.shop.ShopRuntimeManager;
import com.helpmepatch.shop.ShopTelemetryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShopIntentPlannerTest {
    private ShopRuntimeManager runtime;
    private ShopTelemetryService telemetry;
    private PlanValidator validator;
    private ShopIntentPlanner planner;

    @BeforeEach
    void setUp() {
        runtime = mock(ShopRuntimeManager.class);
        telemetry = mock(ShopTelemetryService.class);
        validator = mock(PlanValidator.class);
        when(runtime.enabled()).thenReturn(true);
        when(runtime.status()).thenReturn(Map.of("mode", "LOCAL_LIVE", "running", true));
        when(validator.validate(any(), anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        planner = new ShopIntentPlanner(runtime, telemetry, validator);
    }

    @Test
    void observed_payment_failures_create_metrics_and_approved_rollback_steps() {
        when(telemetry.snapshot("s1", runtime.status())).thenReturn(new ShopMetrics(
            "LOCAL_LIVE", true, "0123456789abcdef0123456789abcdef01234567",
            "abcdef0123456789abcdef0123456789abcdef01",
            0, 0, null, 100, 6, new BigDecimal("0.0600"),
            "probe", Instant.now()));

        PlanProposal proposal = planner.planIfApplicable(
            "Payment checkout errors in the local shop; investigate and roll back", "s1");

        assertThat(proposal).isNotNull();
        assertThat(proposal.source()).isEqualTo("FALLBACK");
        assertThat(proposal.explanation()).contains("6 failed payment requests out of 100");
        assertThat(proposal.plan().steps()).extracting(PlanStep::action)
            .containsExactly("get_shop_metrics", "rollback_shop");
        verify(validator).validate(any(), org.mockito.ArgumentMatchers.eq("s1"));
    }

    @Test
    void no_observed_failure_keeps_the_plan_read_only() {
        when(telemetry.snapshot("s1", runtime.status())).thenReturn(new ShopMetrics(
            "LOCAL_LIVE", true, "0123456789abcdef0123456789abcdef01234567",
            "abcdef0123456789abcdef0123456789abcdef01",
            0, 0, null, 100, 0, BigDecimal.ZERO, "probe", Instant.now()));

        PlanProposal proposal = planner.planIfApplicable(
            "Payment checkout failures in the local shop; restore the service", "s1");

        assertThat(proposal.plan().steps()).extracting(PlanStep::action)
            .containsExactly("get_shop_metrics");
        assertThat(proposal.explanation()).contains("No failed payment requests");
    }

    @Test
    void non_shop_intent_is_left_to_the_existing_planner() {
        assertThat(planner.planIfApplicable("scale order service to 4", "s1")).isNull();
    }

    @Test
    void ordinary_payment_fleet_rollback_is_not_hijacked_by_the_shop_planner() {
        assertThat(planner.planIfApplicable(
            "roll back payment-service in prod to v1.0.4", "s1")).isNull();
    }
}
