package com.helpmepatch.engine;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.domain.FaultMode;
import com.helpmepatch.test.FakeSleeper;
import com.helpmepatch.test.FakeSleeperConfig;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Import(FakeSleeperConfig.class)
class ChaosServiceIT extends PostgresIT {
    @Autowired ChaosService chaos;
    @Autowired FakeSleeper sleeper;

    private final Action deploy = mock(Action.class);
    private final Action scale = mock(Action.class);

    ChaosServiceIT() {
        when(deploy.name()).thenReturn("deploy");
        when(scale.name()).thenReturn("scale");
    }

    private Ctx ctx() {
        return new Ctx("c1", "run-c1", "step-0", 0, false);
    }

    @Test
    void fail_before_apply_consumes_one_count() {
        chaos.configure("c1", "deploy", FaultMode.FAIL_BEFORE_APPLY, 1, 0);
        assertThatThrownBy(() -> chaos.beforeApply(deploy, ctx(), Map.of()))
            .isInstanceOf(TransientException.class);
        assertThatCode(() -> chaos.beforeApply(deploy, ctx(), Map.of()))
            .doesNotThrowAnyException();
    }

    @Test
    void timeout_after_apply_throws_once() {
        chaos.configure("c1", "deploy", FaultMode.TIMEOUT_AFTER_APPLY, 1, 0);
        chaos.beforeApply(deploy, ctx(), Map.of());
        assertThatThrownBy(() -> chaos.afterApply(deploy, ctx(), Map.of()))
            .isInstanceOf(ApplyTimeoutException.class);
        assertThatCode(() -> chaos.afterApply(deploy, ctx(), Map.of()))
            .doesNotThrowAnyException();
    }

    @Test
    void latency_spike_sleeps_once() {
        chaos.configure("c1", "scale", FaultMode.LATENCY_SPIKE, 1, 750);
        chaos.beforeApply(scale, ctx(), Map.of());
        assertThat(sleeper.slept()).containsExactly(750L);
    }

    @Test
    void dry_run_bypasses_chaos_and_does_not_consume() {
        chaos.configure("c1", "deploy", FaultMode.FAIL_BEFORE_APPLY, 1, 0);
        var dry = new Ctx("c1", "run-c1", "step-0", 0, true);
        assertThatCode(() -> chaos.beforeApply(deploy, dry, Map.of()))
            .doesNotThrowAnyException();
        assertThat(chaos.find("c1", "deploy").remainingFailures()).isEqualTo(1);
    }
}
