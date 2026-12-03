package com.helpmepatch.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.AdvancingSleeperConfig;
import com.helpmepatch.test.FakeClock;
import com.helpmepatch.test.FakeClockConfig;
import com.helpmepatch.test.Fixtures;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Import({FakeClockConfig.class, AdvancingSleeperConfig.class})
class GuardSkipIT extends PostgresIT {
    @Autowired ExecutionEngine engine;
    @Autowired SeedService seed;
    @Autowired FleetService fleet;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;
    @Autowired FakeClock clock;

    @BeforeEach
    void fixedClock() {
        clock.set(Instant.parse("2026-12-03T05:00:00Z"));
    }

    private Map<String, Object> guard() {
        return Map.of("metric", "error_rate", "op", "GT", "value", new BigDecimal("0.02"));
    }

    @Test
    void guard_true_runs_the_rollback() {
        String sid = "gs-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        var step = Fixtures.step(steps, run, 0, "rollback",
            Map.of("service", "payment-service", "env", "prod", "targetVersion", "v1.0.4"),
            guard());

        engine.execute(sid, run.id());

        assertThat(runs.findById(sid, run.id()).orElseThrow().status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(steps.findById(step.id()).orElseThrow().status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(fleet.get(sid, "payment-service", "prod").currentVersion()).isEqualTo("v1.0.4");
    }

    @Test
    void guard_false_skips_everything_and_finishes_succeeded() {
        String sid = "gs-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        var step = Fixtures.step(steps, run, 0, "rollback",
            Map.of("service", "order-service", "env", "prod", "targetVersion", "v3.0.1"),
            guard());

        engine.execute(sid, run.id());

        var finished = runs.findById(sid, run.id()).orElseThrow();
        assertThat(finished.status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(finished.outcome()).isEqualTo("GUARD_NOT_MET");
        assertThat(steps.findById(step.id()).orElseThrow().status()).isEqualTo(StepStatus.SKIPPED);
        assertThat(fleet.get(sid, "order-service", "prod").currentVersion()).isEqualTo("v3.0.2");
    }
}
