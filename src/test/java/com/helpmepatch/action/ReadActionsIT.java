package com.helpmepatch.action;

import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReadActionsIT extends PostgresIT {
    @Autowired SeedService seed;
    @Autowired ActionRegistry registry;

    private Ctx ctx(String sessionId) {
        return new Ctx(sessionId, "run-" + sessionId, "step-0", 0, false);
    }

    @Test
    void status_and_metrics_reflect_the_seeded_incident() {
        seed.seedIfEmpty("r1");
        var status = registry.get("get_status").orElseThrow()
            .execute(ctx("r1"), Map.of("service", "payment-service", "env", "prod"), "r1:0");
        assertThat(status.data()).containsEntry("current_version", "v1.0.5");
        assertThat(status.data()).containsEntry("last_healthy_version", "v1.0.4");
        assertThat(status.data()).containsEntry("replicas", 4);

        var metrics = registry.get("get_metrics").orElseThrow()
            .execute(ctx("r1"), Map.of("service", "payment-service", "env", "prod"), "r1:1");
        assertThat((Number) metrics.data().get("error_rate")).isNotNull();
        assertThat(((Number) metrics.data().get("target_error_rate")).doubleValue()).isEqualTo(0.06);
    }

    @Test
    void list_deploys_is_newest_first() {
        seed.seedIfEmpty("r1");
        var result = registry.get("list_deploys").orElseThrow()
            .execute(ctx("r1"), Map.of("service", "payment-service", "env", "prod"), "r1:2");
        @SuppressWarnings("unchecked")
        var deploys = (java.util.List<Map<String, Object>>) result.data().get("deploys");
        assertThat(deploys).hasSize(3);
        assertThat(deploys.get(0)).containsEntry("version", "v1.0.5");
    }

    @Test
    void correlate_changes_names_the_bad_release() {
        seed.seedIfEmpty("r1");
        var result = registry.get("correlate_changes").orElseThrow()
            .execute(ctx("r1"), Map.of("service", "payment-service", "env", "prod"), "r1:3");
        assertThat((String) result.data().get("correlation")).contains("v1.0.5").contains("v1.0.4");
        assertThat((java.util.List<?>) result.data().get("log_samples")).hasSize(5);
    }

    @Test
    void unknown_service_fails_precondition() {
        seed.seedIfEmpty("r1");
        var pre = registry.get("get_status").orElseThrow()
            .check(ctx("r1"), Map.of("service", "nope", "env", "prod"));
        assertThat(pre.ok()).isFalse();
    }

    @Test
    void read_actions_are_read_only_and_non_compensable() {
        for (String name : java.util.List.of("get_status", "get_metrics", "list_deploys", "correlate_changes")) {
            var action = registry.get(name).orElseThrow();
            assertThat(action.riskTier(Map.of())).isEqualTo(com.helpmepatch.domain.RiskTier.READ);
            assertThat(action.compensable()).isFalse();
        }
    }
}
