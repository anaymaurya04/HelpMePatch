package com.helpmepatch.action;

import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.FakeClock;
import com.helpmepatch.test.FakeClockConfig;
import com.helpmepatch.test.PostgresIT;
import com.helpmepatch.repo.SessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Import(FakeClockConfig.class)
class DeployActionIT extends PostgresIT {
    @Autowired SeedService seed;
    @Autowired ActionRegistry registry;
    @Autowired FleetService fleet;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeClock clock;
    @Autowired SessionRepository sessions;

    @BeforeEach
    void resetClock() {
        clock.set(Instant.now());
        sessions.deleteAll("d1");
    }

    private Ctx ctx() {
        return new Ctx("d1", "run-d1", "step-0", 0, false);
    }

    private Map<String, Object> params(String version) {
        return Map.of("service", "payment-service", "env", "prod", "targetVersion", version);
    }

    @Test
    void deploy_updates_version_and_history_once() {
        seed.seedIfEmpty("d1");
        var action = registry.get("deploy").orElseThrow();
        assertThat(action.check(ctx(), params("v2.1.0")).ok()).isTrue();
        var before = action.snapshot(ctx(), params("v2.1.0"));
        assertThat(action.execute(ctx(), params("v2.1.0"), "run-d1:0").ok()).isTrue();
        assertThat(fleet.get("d1", "payment-service", "prod").currentVersion()).isEqualTo("v2.1.0");
        assertThat(action.execute(ctx(), params("v2.1.0"), "run-d1:0").ok()).isTrue();
        assertThat(jdbc.queryForObject(
            "select count(*) from deploys where session_id='d1' and step_key='run-d1:0'", Integer.class))
            .isEqualTo(1);
        assertThat(action.reconcile(ctx(), params("v2.1.0"), before)).isTrue();
    }

    @Test
    void faulty_deploy_fails_verify_after_settle() {
        seed.seedIfEmpty("d1");
        var action = registry.get("deploy").orElseThrow();
        var params = Map.<String, Object>of(
            "service", "payment-service", "env", "staging", "targetVersion", "v2.2.0-faulty");
        assertThat(action.execute(ctx(), params, "run-d1:1").ok()).isTrue();
        clock.advanceMillis(3000);
        assertThat(action.verify(ctx(), params).passed()).isFalse();
    }

    @Test
    void healthy_deploy_passes_verify_after_settle() {
        seed.seedIfEmpty("d1");
        var action = registry.get("deploy").orElseThrow();
        assertThat(action.execute(ctx(), params("v2.1.0"), "run-d1:2").ok()).isTrue();
        clock.advanceMillis(3000);
        assertThat(action.verify(ctx(), params("v2.1.0")).passed()).isTrue();
    }

    @Test
    void compensation_restores_the_previous_version() {
        seed.seedIfEmpty("d1");
        var action = registry.get("deploy").orElseThrow();
        var before = action.snapshot(ctx(), params("v2.1.0"));
        action.execute(ctx(), params("v2.1.0"), "run-d1:3");
        assertThat(action.compensate(ctx(), params("v2.1.0"), before, "run-d1:3:comp").ok()).isTrue();
        assertThat(fleet.get("d1", "payment-service", "prod").currentVersion()).isEqualTo("v1.0.5");
        assertThat(jdbc.queryForObject(
            "select kind from deploys where session_id='d1' and step_key='run-d1:3:comp'", String.class))
            .isEqualTo("ROLLBACK");
    }

    @Test
    void unknown_version_is_rejected() {
        seed.seedIfEmpty("d1");
        assertThat(registry.get("deploy").orElseThrow()
            .check(ctx(), params("v9.9.9")).ok()).isFalse();
    }

    @Test
    void risk_tier_is_high_in_prod_and_low_in_staging() {
        var action = registry.get("deploy").orElseThrow();
        assertThat(action.riskTier(Map.of("env", "prod"))).isEqualTo(RiskTier.HIGH);
        assertThat(action.riskTier(Map.of("env", "staging"))).isEqualTo(RiskTier.LOW);
    }
}
