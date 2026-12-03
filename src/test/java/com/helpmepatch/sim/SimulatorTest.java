package com.helpmepatch.sim;

import com.helpmepatch.domain.Release;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.repo.ReleaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SimulatorTest {
    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    private final ReleaseRepository releases = mock(ReleaseRepository.class);
    private final SimulatorService sim = new SimulatorService(releases);

    @BeforeEach
    void catalog() {
        when(releases.find(anyString(), anyString())).thenAnswer(inv -> {
            String version = inv.getArgument(1);
            return switch (version) {
                case "v1.0.4", "v2.1.0", "v2.3.1", "v3.0.2" ->
                    Optional.of(new Release(inv.getArgument(0), version, true, "ok"));
                case "v1.0.5", "v2.2.0-faulty" ->
                    Optional.of(new Release(inv.getArgument(0), version, false, "bad"));
                default -> Optional.empty();
            };
        });
    }

    private ServiceState state(String version, double startErrorRate, Instant updatedAt) {
        return new ServiceState("s1", "payment-service", "prod", version, 4, false,
            BigDecimal.valueOf(startErrorRate).setScale(4), updatedAt);
    }

    @Test
    void healthy_target_is_00030() {
        assertThat(sim.targetFor(new Release("payment-service", "v1.0.4", true, "ok")))
            .isEqualByComparingTo("0.0030");
        assertThat(sim.targetFor(new Release("payment-service", "v1.0.5", false, "bad")))
            .isEqualByComparingTo("0.0600");
    }

    @Test
    void rollback_to_healthy_crosses_threshold_after_about_1_8s() {
        var state = state("v1.0.4", 0.0600, T0);
        var at0 = sim.effective(state, T0);
        var at18 = sim.effective(state, T0.plusMillis(1800));
        var at30 = sim.effective(state, T0.plusMillis(3000));
        assertThat(at0.errorRate()).isGreaterThan(new BigDecimal("0.059"));
        assertThat(at18.errorRate()).isLessThan(new BigDecimal("0.021"));
        assertThat(at30.errorRate()).isLessThan(new BigDecimal("0.012"));
    }

    @Test
    void faulty_deploy_crosses_threshold_after_about_half_a_second() {
        var state = state("v2.2.0-faulty", 0.0030, T0);
        var at06 = sim.effective(state, T0.plusMillis(600));
        assertThat(at06.errorRate()).isGreaterThan(new BigDecimal("0.019"));
    }

    @Test
    void noise_stays_within_400_millionths_of_the_transition_curve() {
        var state = state("v1.0.4", 0.0600, T0);
        for (int second = 0; second < 60; second++) {
            var metrics = sim.effective(state, T0.plusSeconds(second));
            double base = 0.0030 + (0.0600 - 0.0030) * Math.exp(-second / 1.5);
            assertThat(metrics.errorRate().doubleValue())
                .isBetween(base - 0.00045, base + 0.00045);
        }
    }

    @Test
    void latency_formula_matches_endpoints() {
        var healthy = sim.effective(state("v1.0.4", 0.0600, T0), T0.plusSeconds(30));
        var unhealthy = sim.effective(state("v1.0.5", 0.0600, T0), T0);
        assertThat(healthy.latencyMs()).isBetween(60, 70);
        assertThat(unhealthy.latencyMs()).isBetween(440, 450);
    }

    @Test
    void same_five_second_bucket_is_deterministic() {
        var a = sim.effective(state("v1.0.4", 0.0600, T0.plusMillis(100)),
            T0.plusMillis(1100));
        var b = sim.effective(state("v1.0.4", 0.0600, T0.plusMillis(900)),
            T0.plusMillis(1900));
        assertThat(a.errorRate()).isEqualByComparingTo(b.errorRate());
    }

    @Test
    void start_value_is_effective_before_the_write() {
        var state = state("v1.0.5", 0.0600, T0.minusSeconds(10));
        assertThat(sim.startValue(state, T0)).isEqualByComparingTo(sim.effective(state, T0).errorRate());
    }

    @Test
    void future_update_timestamp_does_not_produce_nan_metrics() {
        var state = state("v2.1.0", 0.0030, T0.plusSeconds(60));
        var metrics = sim.effective(state, T0);
        assertThat(metrics.errorRate()).isBetween(
            new BigDecimal("0.0025"), new BigDecimal("0.0035"));
    }
}
