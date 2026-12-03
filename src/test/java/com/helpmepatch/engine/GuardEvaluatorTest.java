package com.helpmepatch.engine;

import com.helpmepatch.domain.Release;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.repo.ReleaseRepository;
import com.helpmepatch.sim.SimulatorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GuardEvaluatorTest {
    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant NOW = T0.plusSeconds(60);

    private final ReleaseRepository releases = mock(ReleaseRepository.class);
    private final GuardEvaluator guard = new GuardEvaluator(new SimulatorService(releases));

    @BeforeEach
    void catalog() {
        when(releases.find(anyString(), anyString()))
            .thenReturn(Optional.of(new Release("payment-service", "v1.0.5", false, "bad")));
    }

    private ServiceState state(double errorRate) {
        return new ServiceState("g1", "payment-service", "prod", "v1.0.5", 4, false,
            BigDecimal.valueOf(errorRate), T0);
    }

    private Map<String, Object> guard(String metric, String op, String value) {
        return Map.of("metric", metric, "op", op, "value", new BigDecimal(value));
    }

    @Test
    void error_006_gt_002_passes() {
        var result = guard.evaluate(guard("error_rate", "GT", "0.02"), state(0.06), NOW);
        assertThat(result.passed()).isTrue();
        assertThat(result.observed()).isBetween(
            new BigDecimal("0.0590"), new BigDecimal("0.0610"));
    }

    @Test
    void healthy_0003_gt_002_fails() {
        when(releases.find(anyString(), anyString()))
            .thenReturn(Optional.of(new Release("payment-service", "v3.0.2", true, "ok")));
        var healthy = new ServiceState("g1", "payment-service", "prod", "v3.0.2", 3, false,
            new BigDecimal("0.0030"), T0);
        var result = guard.evaluate(guard("error_rate", "GT", "0.02"), healthy, NOW);
        assertThat(result.passed()).isFalse();
    }

    @Test
    void latency_445_gte_400_passes() {
        var result = guard.evaluate(guard("latency_ms", "GTE", "400"), state(0.06), NOW);
        assertThat(result.passed()).isTrue();
        assertThat(result.observed().intValue()).isGreaterThanOrEqualTo(400);
    }

    @Test
    void unknown_metric_throws() {
        assertThatThrownBy(() -> guard.evaluate(guard("cpu", "GT", "1"), state(0.06), NOW))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("cpu");
    }
}
