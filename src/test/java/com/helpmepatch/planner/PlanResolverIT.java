package com.helpmepatch.planner;

import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PlanResolverIT extends PostgresIT {
    @Autowired SeedService seed;
    @Autowired PlanResolver resolver;

    private Plan rollback(Map<String, Object> params) {
        return new Plan("rollback the bad release",
            List.of(new PlanStep("rollback", params, null)), false, null);
    }

    private IntentNormalizer.NormalizedIntent intent(String env, String sourceEnv) {
        return new IntentNormalizer.NormalizedIntent(
            null, env, sourceEnv, false, null, null, "INFO", "", "UNKNOWN");
    }

    @Test
    void fills_default_env_and_rollback_target() {
        seed.seedIfEmpty("p1");
        var plan = rollback(Map.of("service", "payment-service"));
        var resolved = resolver.resolve(plan, "p1", intent("prod", null));
        assertThat(resolved.errors()).isEmpty();
        assertThat(resolved.plan().steps().get(0).params())
            .containsEntry("env", "prod").containsEntry("targetVersion", "v1.0.4");
    }

    @Test
    void refuses_when_no_healthy_target_exists() {
        seed.seedIfEmpty("p1");
        var plan = rollback(Map.of("service", "payment-service", "env", "staging"));
        assertThat(resolver.resolve(plan, "p1", intent("staging", null)).errors()).isNotEmpty();
    }

    @Test
    void leaves_other_actions_alone_apart_from_the_default_env() {
        seed.seedIfEmpty("p1");
        var plan = new Plan("scale",
            List.of(new PlanStep("scale", Map.of("service", "payment-service", "replicas", 5), null)),
            false, null);
        var resolved = resolver.resolve(plan, "p1", intent("prod", null));
        assertThat(resolved.errors()).isEmpty();
        assertThat(resolved.plan().steps().get(0).params())
            .containsEntry("env", "prod").containsEntry("replicas", 5);
    }

    @Test
    void drops_unknown_params_and_fills_missing_scale_fields() {
        seed.seedIfEmpty("p1");
        var plan = new Plan("scale",
            List.of(new PlanStep("scale", Map.of(
                "service", "payment-service", "targetVersion", "v1.0.5"), null)),
            false, null);
        var normalized = new IntentNormalizer.NormalizedIntent(
            "payment-service", "prod", null, true, null, 4, "INFO", "", "SCALE");

        var resolved = resolver.resolve(plan, "p1", normalized);

        assertThat(resolved.errors()).isEmpty();
        assertThat(resolved.plan().steps().get(0).params())
            .containsEntry("env", "prod")
            .containsEntry("replicas", 4)
            .doesNotContainKey("targetVersion");
    }

    @Test
    void clears_a_spurious_clarification_when_steps_are_present() {
        seed.seedIfEmpty("p1");
        var plan = new Plan("rollback with an unnecessary question",
            List.of(new PlanStep("rollback", Map.of("service", "payment-service"), null)),
            true, "Which environment?");

        var resolved = resolver.resolve(plan, "p1", intent("prod", null));

        assertThat(resolved.plan().clarificationNeeded()).isFalse();
        assertThat(resolved.plan().clarificationQuestion()).isNull();
        assertThat(resolved.plan().steps().get(0).params())
            .containsEntry("env", "prod")
            .containsEntry("targetVersion", "v1.0.4");
    }

    @Test
    void defaults_read_actions_to_the_source_environment_for_promotions() {
        var plan = new Plan("check staging before promotion",
            List.of(new PlanStep("get_status", Map.of("service", "payment-service"), null)),
            false, null);

        var resolved = resolver.resolve(plan, "p1", intent("prod", "staging"));

        assertThat(resolved.errors()).isEmpty();
        assertThat(resolved.plan().steps().get(0).params()).containsEntry("env", "staging");
    }
}
