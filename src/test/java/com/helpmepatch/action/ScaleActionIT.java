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

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Import(FakeClockConfig.class)
class ScaleActionIT extends PostgresIT {
    @Autowired SeedService seed;
    @Autowired ActionRegistry registry;
    @Autowired FleetService fleet;
    @Autowired FakeClock clock;

    @BeforeEach
    void resetClock() {
        clock.set(Instant.now());
    }

    private Ctx ctx() {
        return new Ctx("sc1", "run-sc1", "step-0", 0, false);
    }

    private Map<String, Object> params(int replicas) {
        return Map.of("service", "payment-service", "env", "prod", "replicas", replicas);
    }

    @Test
    void scale_changes_replicas_and_compensates() {
        seed.seedIfEmpty("sc1");
        var action = registry.get("scale").orElseThrow();
        assertThat(action.check(ctx(), params(5)).ok()).isTrue();
        var before = action.snapshot(ctx(), params(5));
        action.execute(ctx(), params(5), "run-sc1:0");
        assertThat(fleet.get("sc1", "payment-service", "prod").replicas()).isEqualTo(5);
        assertThat(action.reconcile(ctx(), params(5), before)).isTrue();
        assertThat(action.verify(ctx(), params(5)).passed()).isTrue();
        action.compensate(ctx(), params(5), before, "run-sc1:0:comp");
        assertThat(fleet.get("sc1", "payment-service", "prod").replicas()).isEqualTo(4);
    }

    @Test
    void eight_replicas_is_allowed() {
        seed.seedIfEmpty("sc1");
        var action = registry.get("scale").orElseThrow();
        assertThat(action.check(ctx(), params(8)).ok()).isTrue();
        action.execute(ctx(), params(8), "run-sc1:1");
        assertThat(fleet.get("sc1", "payment-service", "prod").replicas()).isEqualTo(8);
    }

    @Test
    void partial_apply_writes_the_midpoint_and_reconcile_fails() {
        seed.seedIfEmpty("sc1");
        var action = registry.get("scale").orElseThrow();
        var partial = (PartialApplyAction) action;
        var before = action.snapshot(ctx(), params(5));
        var result = partial.executePartial(ctx(), params(5), "run-sc1:2");
        assertThat(result.data()).containsEntry("replicas", 4);
        assertThat(fleet.get("sc1", "payment-service", "prod").replicas()).isEqualTo(4);
        assertThat(action.reconcile(ctx(), params(5), before)).isFalse();
        action.execute(ctx(), params(5), "run-sc1:2");
        assertThat(fleet.get("sc1", "payment-service", "prod").replicas()).isEqualTo(5);
    }

    @Test
    void out_of_range_replicas_are_rejected() {
        seed.seedIfEmpty("sc1");
        var action = registry.get("scale").orElseThrow();
        assertThat(action.check(ctx(), params(0)).ok()).isFalse();
        assertThat(action.check(ctx(), params(21)).ok()).isFalse();
    }
}
