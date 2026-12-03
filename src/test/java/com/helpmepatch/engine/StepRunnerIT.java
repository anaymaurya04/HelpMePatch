package com.helpmepatch.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.Source;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.domain.Via;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.FakeClock;
import com.helpmepatch.test.FakeClockConfig;
import com.helpmepatch.test.FakeSleeperConfig;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Import({FakeSleeperConfig.class, FakeClockConfig.class})
class StepRunnerIT extends PostgresIT {
    @Autowired StepRunner runner;
    @Autowired SeedService seed;
    @Autowired ActionRegistry registry;
    @Autowired FleetService fleet;
    @Autowired JdbcTemplate jdbc;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;
    @Autowired FakeClock clock;

    private Run newRun(String sessionId) {
        var run = new Run("run-" + sessionId, sessionId, "goal", "demo-engineer", "engineer",
            Via.INTENT, Source.FALLBACK, RunStatus.PLANNED, null, null, null,
            mapper.createObjectNode(), mapper.createObjectNode(), Instant.now(), Instant.now());
        runs.insert(run);
        return run;
    }

    private RunStep step(Run run, int index, String action, Map<String, Object> params) {
        var step = new RunStep("step-" + run.sessionId() + "-" + index, run.sessionId(), run.id(),
            index, action, params, null, "ALLOW", StepStatus.PENDING,
            run.id() + ":" + index, null, null, null, null, 0);
        steps.insertAll(List.of(step));
        return step;
    }

    @Test
    void same_step_key_changes_state_once() {
        String sessionId = "sr-" + UUID.randomUUID();
        seed.seedIfEmpty(sessionId);
        var run = newRun(sessionId);
        var action = registry.get("deploy").orElseThrow();
        var params = Map.<String, Object>of(
            "service", "payment-service", "env", "prod", "targetVersion", "v2.1.0");
        var step = step(run, 0, "deploy", params);

        runner.run(new Ctx(sessionId, run.id(), step.id(), 0, false), step, action);
        runner.run(new Ctx(sessionId, run.id(), step.id(), 0, false), step, action);

        assertThat(jdbc.queryForObject(
            "select count(*) from deploys where session_id = ? and step_key = ?",
            Integer.class, sessionId, run.id() + ":0"))
            .isEqualTo(1);
        assertThat(fleet.get(sessionId, "payment-service", "prod").currentVersion())
            .isEqualTo("v2.1.0");
    }

    @Test
    void healthy_step_reaches_succeeded_after_the_settle_window_is_skipped() {
        String sessionId = "sr-" + UUID.randomUUID();
        seed.seedIfEmpty(sessionId);
        clock.set(Instant.parse("2026-12-03T10:00:00Z"));
        var run = newRun(sessionId);
        var action = registry.get("scale").orElseThrow();
        var params = Map.<String, Object>of(
            "service", "order-service", "env", "prod", "replicas", 5);
        var step = step(run, 0, "scale", params);

        var outcome = runner.run(new Ctx(sessionId, run.id(), step.id(), 0, false), step, action);

        assertThat(outcome.status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(steps.findById(step.id()).orElseThrow().status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(fleet.get(sessionId, "order-service", "prod").replicas()).isEqualTo(5);
    }
}
