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

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import({FakeClockConfig.class, AdvancingSleeperConfig.class})
class ExecutionEngineIT extends PostgresIT {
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

    @Test
    void deploy_succeeds_and_transitions_to_succeeded() {
        String sid = "ee-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        var step = Fixtures.step(steps, run, 0, "deploy",
            Map.of("service", "payment-service", "env", "prod", "targetVersion", "v2.1.0"));

        engine.execute(sid, run.id());

        var finished = runs.findById(sid, run.id()).orElseThrow();
        assertThat(finished.status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(finished.outcome()).isNull();
        assertThat(steps.findById(step.id()).orElseThrow().status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(fleet.get(sid, "payment-service", "prod").currentVersion()).isEqualTo("v2.1.0");
    }

    @Test
    void a_second_claim_loses() {
        String sid = "ee-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));

        engine.execute(sid, run.id());
        assertThatThrownBy(() -> engine.execute(sid, run.id()))
            .isInstanceOf(IllegalStateTransitionException.class);
    }

    @Test
    void failed_verify_compensates_the_applied_steps() {
        String sid = "ee-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "payment-service", "env", "staging", "replicas", 3));
        Fixtures.step(steps, run, 1, "deploy",
            Map.of("service", "payment-service", "env", "staging",
                "targetVersion", "v2.2.0-faulty"));

        engine.execute(sid, run.id());

        var finished = runs.findById(sid, run.id()).orElseThrow();
        assertThat(finished.status()).isEqualTo(RunStatus.ROLLED_BACK);
        assertThat(fleet.get(sid, "payment-service", "staging").currentVersion()).isEqualTo("v2.1.0");
        assertThat(fleet.get(sid, "payment-service", "staging").replicas()).isEqualTo(1);
    }
}
