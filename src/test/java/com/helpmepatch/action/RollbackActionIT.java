package com.helpmepatch.action;

import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.FakeClock;
import com.helpmepatch.test.FakeClockConfig;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Import(FakeClockConfig.class)
class RollbackActionIT extends PostgresIT {
    @Autowired SeedService seed;
    @Autowired ActionRegistry registry;
    @Autowired FleetService fleet;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeClock clock;

    @BeforeEach
    void resetClock() {
        clock.set(Instant.now());
    }

    private Ctx ctx() {
        return new Ctx("rb1", "run-rb1", "step-0", 0, false);
    }

    private Map<String, Object> params(String version) {
        return Map.of("service", "payment-service", "env", "prod", "targetVersion", version);
    }

    @Test
    void rollback_restores_the_healthy_version_and_compensates() {
        seed.seedIfEmpty("rb1");
        var action = registry.get("rollback").orElseThrow();
        assertThat(action.check(ctx(), params("v1.0.4")).ok()).isTrue();
        var before = action.snapshot(ctx(), params("v1.0.4"));
        action.execute(ctx(), params("v1.0.4"), "run-rb1:0");
        assertThat(fleet.get("rb1", "payment-service", "prod").currentVersion()).isEqualTo("v1.0.4");
        clock.advanceMillis(3000);
        assertThat(action.verify(ctx(), params("v1.0.4")).passed()).isTrue();

        assertThat(action.compensate(ctx(), params("v1.0.4"), before, "run-rb1:0:comp").ok()).isTrue();
        assertThat(fleet.get("rb1", "payment-service", "prod").currentVersion()).isEqualTo("v1.0.5");
    }

    @Test
    void missing_target_is_rejected() {
        seed.seedIfEmpty("rb1");
        assertThat(registry.get("rollback").orElseThrow()
            .check(ctx(), Map.of("service", "payment-service", "env", "prod")).ok()).isFalse();
    }

    @Test
    void target_equal_to_current_is_rejected() {
        seed.seedIfEmpty("rb1");
        assertThat(registry.get("rollback").orElseThrow()
            .check(ctx(), params("v1.0.5")).ok()).isFalse();
    }

    @Test
    void unhealthy_target_is_rejected() {
        seed.seedIfEmpty("rb1");
        assertThat(registry.get("rollback").orElseThrow()
            .check(ctx(), params("v2.2.0-faulty")).ok()).isFalse();
    }
}
