package com.helpmepatch.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.domain.Role;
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
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import({FakeClockConfig.class, AdvancingSleeperConfig.class})
class UndoIT extends PostgresIT {
    @Autowired UndoService undo;
    @Autowired ExecutionEngine engine;
    @Autowired SeedService seed;
    @Autowired FleetService fleet;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeClock clock;

    @BeforeEach
    void fixedClock() {
        clock.set(Instant.parse("2026-12-03T05:00:00Z"));
    }

    private String sid() {
        return "un-" + UUID.randomUUID();
    }

    private String succeededRun(String sid, String action, Map<String, Object> params) {
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, action, params);
        engine.execute(sid, run.id());
        assertThat(runs.findById(sid, run.id()).orElseThrow().status()).isEqualTo(RunStatus.SUCCEEDED);
        return run.id();
    }

    @Test
    void engineer_can_undo_a_scale() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        String runId = succeededRun(sid, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));

        undo.undo(sid, runId, Role.engineer, "demo-engineer");

        assertThat(runs.findById(sid, runId).orElseThrow().status()).isEqualTo(RunStatus.ROLLED_BACK);
        assertThat(fleet.get(sid, "order-service", "prod").replicas()).isEqualTo(3);
    }

    @Test
    void release_lead_can_undo_a_prod_deploy() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        String runId = succeededRun(sid, "deploy",
            Map.of("service", "payment-service", "env", "prod", "targetVersion", "v2.1.0"));

        undo.undo(sid, runId, Role.release_lead, "demo-lead");

        assertThat(runs.findById(sid, runId).orElseThrow().status()).isEqualTo(RunStatus.ROLLED_BACK);
        assertThat(fleet.get(sid, "payment-service", "prod").currentVersion()).isEqualTo("v1.0.5");
    }

    @Test
    void engineer_can_undo_a_prod_deploy_because_the_inverse_is_rollback() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        String runId = succeededRun(sid, "deploy",
            Map.of("service", "payment-service", "env", "prod", "targetVersion", "v2.1.0"));

        undo.undo(sid, runId, Role.engineer, "demo-engineer");

        assertThat(runs.findById(sid, runId).orElseThrow().status()).isEqualTo(RunStatus.ROLLED_BACK);
        assertThat(fleet.get(sid, "payment-service", "prod").currentVersion()).isEqualTo("v1.0.5");
    }

    @Test
    void undo_of_a_rollback_is_evaluated_as_a_deploy() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        String runId = succeededRun(sid, "rollback",
            Map.of("service", "payment-service", "env", "prod", "targetVersion", "v1.0.4"));

        assertThatThrownBy(() -> undo.undo(sid, runId, Role.engineer, "demo-engineer"))
            .isInstanceOfSatisfying(UndoForbiddenException.class,
                e -> assertThat(e.requiredRole()).isEqualTo(Role.release_lead));
    }

    @Test
    void undo_of_a_status_update_is_itself_a_status_update() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        String runId = succeededRun(sid, "post_status_update",
            Map.of("message", "investigating payment latency", "severity", "WARN"));

        undo.undo(sid, runId, Role.engineer, "demo-engineer");

        assertThat(jdbc.queryForObject(
            "select count(*) from incident_events where session_id = ? and kind = 'RETRACTION'",
            Integer.class, sid)).isEqualTo(1);
        assertThat(runs.findById(sid, runId).orElseThrow().status()).isEqualTo(RunStatus.ROLLED_BACK);
    }

    @Test
    void undo_of_a_page_oncall_is_409() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        String runId = succeededRun(sid, "page_oncall",
            Map.of("service", "payment-service", "message", "payment down"));

        assertThatThrownBy(() -> undo.undo(sid, runId, Role.release_lead, "demo-lead"))
            .isInstanceOf(UndoNotPossibleException.class)
            .hasMessageContaining("not compensable");
    }

    @Test
    void undo_only_applies_to_succeeded_runs() {
        String sid = sid();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));

        assertThatThrownBy(() -> undo.undo(sid, run.id(), Role.engineer, "demo-engineer"))
            .isInstanceOf(UndoNotPossibleException.class);
    }
}
