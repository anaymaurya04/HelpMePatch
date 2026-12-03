package com.helpmepatch.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.AuditEntry;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Import({FakeClockConfig.class, AdvancingSleeperConfig.class})
class CompensationOrderIT extends PostgresIT {
    @Autowired ExecutionEngine engine;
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

    @Test
    void compensation_runs_in_reverse_and_restores_state() {
        String sid = "co-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        var scale = Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "payment-service", "env", "staging", "replicas", 3));
        var deploy = Fixtures.step(steps, run, 1, "deploy",
            Map.of("service", "payment-service", "env", "staging",
                "targetVersion", "v2.2.0-faulty"));

        engine.execute(sid, run.id());

        assertThat(runs.findById(sid, run.id()).orElseThrow().status()).isEqualTo(RunStatus.ROLLED_BACK);
        List<String> compensated = audit.list(sid).stream()
            .filter(e -> e.eventType().equals("COMPENSATE_STEP"))
            .map(AuditEntry::stepId)
            .toList();
        assertThat(compensated).containsExactly(deploy.id(), scale.id());
        assertThat(fleet.get(sid, "payment-service", "staging").currentVersion()).isEqualTo("v2.1.0");
        assertThat(fleet.get(sid, "payment-service", "staging").replicas()).isEqualTo(1);
    }
}
