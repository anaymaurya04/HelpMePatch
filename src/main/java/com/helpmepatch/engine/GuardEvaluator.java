package com.helpmepatch.engine;

import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.sim.EffectiveMetrics;
import com.helpmepatch.sim.SimulatorService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Component
public class GuardEvaluator {
    private final SimulatorService simulator;

    public GuardEvaluator(SimulatorService simulator) {
        this.simulator = simulator;
    }

    public GuardResult evaluate(Map<String, Object> guard, ServiceState state, Instant now) {
        if (guard == null) {
            throw new IllegalArgumentException("guard is required");
        }
        String metric = String.valueOf(guard.get("metric"));
        String op = String.valueOf(guard.get("op"));
        BigDecimal value = new BigDecimal(String.valueOf(guard.get("value")));

        EffectiveMetrics metrics = simulator.effective(state, now);
        BigDecimal observed = switch (metric) {
            case "error_rate" -> metrics.errorRate();
            case "latency_ms" -> BigDecimal.valueOf(metrics.latencyMs());
            default -> throw new IllegalArgumentException("Unknown guard metric: " + metric);
        };

        boolean passed = switch (op) {
            case "LT" -> observed.compareTo(value) < 0;
            case "LTE" -> observed.compareTo(value) <= 0;
            case "GT" -> observed.compareTo(value) > 0;
            case "GTE" -> observed.compareTo(value) >= 0;
            default -> throw new IllegalArgumentException("Unknown guard op: " + op);
        };
        return new GuardResult(passed, metric, op, value, observed);
    }
}
