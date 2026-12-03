package com.helpmepatch.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.AuditEntry;
import com.helpmepatch.domain.FaultMode;
import com.helpmepatch.domain.RunStatus;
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

@Import({FakeClockConfig.class, AdvancingSleeperConfig.class})
class ReconcileIT extends PostgresIT {
    @Autowired ExecutionEngine engine;
    @Autowired ChaosService chaos;
    @Autowired SeedService seed;
    @Autowired FleetService fleet;
    @Autowired AuditService audit;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;
    @Autowired FakeClock clock;

    @BeforeEach
    void fixedClock() {
        clock.set(Instant.parse("2026-12-03T05:00:00Z"));
    }

    private Map<String, Object> scaleParams() {
        return Map.of("service", "order-service", "env", "prod", "replicas", 5);
    }

    @Test
    void timeout_after_apply_lands_once_and_reconciles() {
        String sid = "rc-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        chaos.configure(sid, "scale", FaultMode.TIMEOUT_AFTER_APPLY, 1, 0);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale", scaleParams());

        engine.execute(sid, run.id());

        assertThat(fleet.get(sid, "order-service", "prod").replicas()).isEqualTo(5);
        assertThat(runs.findById(sid, run.id()).orElseThrow().status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(audit.list(sid)).extracting(AuditEntry::eventType)
            .contains("STEP_RECONCILED");
    }

    @Test
    void partial_apply_reconciles_mismatch_then_completes() {
        String sid = "rc-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        chaos.configure(sid, "scale", FaultMode.PARTIAL_APPLY, 1, 0);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale", scaleParams());

        engine.execute(sid, run.id());

        assertThat(fleet.get(sid, "order-service", "prod").replicas()).isEqualTo(5);
        assertThat(runs.findById(sid, run.id()).orElseThrow().status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(audit.list(sid)).extracting(AuditEntry::eventType)
            .contains("STEP_RETRY")
            .contains("STEP_EXECUTE");
    }
}
