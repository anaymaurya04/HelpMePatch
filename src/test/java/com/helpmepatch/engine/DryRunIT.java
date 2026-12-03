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
import com.helpmepatch.test.FakeClockConfig;
import com.helpmepatch.test.Fixtures;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Import(FakeClockConfig.class)
class DryRunIT extends PostgresIT {
    @Autowired DryRunService dryRun;
    @Autowired ChaosService chaos;
    @Autowired SeedService seed;
    @Autowired FleetService fleet;
    @Autowired AuditService audit;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;

    private String sid() {
        return "dr-" + UUID.randomUUID();
    }

    @Test
    void dry_run_leaves_the_database_unchanged_and_consumes_no_chaos() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        chaos.configure(sid, "deploy", FaultMode.FAIL_BEFORE_APPLY, 1, 0);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "deploy",
            Map.of("service", "payment-service", "env", "prod", "targetVersion", "v2.1.0"));

        var diffs = dryRun.dryRun(run, steps.findByRun(run.id()));

        assertThat(diffs).hasSize(1);
        assertThat(diffs.get(0).changes()).anySatisfy(c -> {
            assertThat(c.field()).isEqualTo("current_version");
            assertThat(c.from()).isEqualTo("v1.0.5");
            assertThat(c.to()).isEqualTo("v2.1.0");
        });
        assertThat(fleet.get(sid, "payment-service", "prod").currentVersion()).isEqualTo("v1.0.5");
        assertThat(chaos.find(sid, "deploy").remainingFailures()).isEqualTo(1);
        assertThat(audit.list(sid)).extracting(AuditEntry::eventType).containsExactly("DRY_RUN");
    }

    @Test
    void multi_step_dry_run_sees_earlier_steps() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));
        Fixtures.step(steps, run, 1, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 6));

        var diffs = dryRun.dryRun(run, steps.findByRun(run.id()));

        assertThat(((Number) diffs.get(1).before().get("replicas")).intValue()).isEqualTo(5);
        assertThat(((Number) diffs.get(1).after().get("replicas")).intValue()).isEqualTo(6);
        assertThat(fleet.get(sid, "order-service", "prod").replicas()).isEqualTo(3);
    }

    @Test
    void false_guard_stops_the_preview_and_marks_the_rest_skipped() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "rollback",
            Map.of("service", "order-service", "env", "prod", "targetVersion", "v3.0.1"),
            Map.of("metric", "error_rate", "op", "GT", "value", new BigDecimal("0.02")));
        Fixtures.step(steps, run, 1, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));

        var diffs = dryRun.dryRun(run, steps.findByRun(run.id()));

        assertThat(diffs.get(0).guardResult()).isFalse();
        assertThat(diffs.get(0).error()).isEqualTo("GUARD_NOT_MET");
        assertThat(diffs.get(1).error()).isEqualTo("SKIPPED_BY_GUARD");
        assertThat(diffs.get(1).changes()).isEmpty();
        assertThat(fleet.get(sid, "order-service", "prod").currentVersion()).isEqualTo("v3.0.2");
    }

    @Test
    void dry_run_does_not_change_run_status() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));

        dryRun.dryRun(run, steps.findByRun(run.id()));

        assertThat(runs.findById(sid, run.id()).orElseThrow().status()).isEqualTo(RunStatus.PLANNED);
    }
}
