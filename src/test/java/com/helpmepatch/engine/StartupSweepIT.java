package com.helpmepatch.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.AuditEntry;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.Fixtures;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class StartupSweepIT extends PostgresIT {
    @Autowired StartupSweep sweep;
    @Autowired SeedService seed;
    @Autowired AuditService audit;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;

    @Test
    void startup_sweep_aborts_running_runs_without_compensating() {
        String sid = "ss-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid, RunStatus.RUNNING);
        var step = Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));
        steps.updateBefore(step.id(), Map.of("replicas", 3));
        steps.updateStatus(step.id(), StepStatus.SUCCEEDED);

        sweep.sweep();

        assertThat(runs.findById(sid, run.id()).orElseThrow().status()).isEqualTo(RunStatus.ABORTED);
        assertThat(steps.findById(step.id()).orElseThrow().status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(audit.list(sid)).extracting(AuditEntry::eventType).contains("RUN_FINISHED");
        assertThat(audit.list(sid)).extracting(AuditEntry::payloadText)
            .anyMatch(p -> p.contains("STARTUP_SWEEP"));
    }
}
