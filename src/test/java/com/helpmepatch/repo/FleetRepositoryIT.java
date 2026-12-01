package com.helpmepatch.repo;

import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class FleetRepositoryIT extends PostgresIT {
    @Autowired FleetRepository fleet;
    @Autowired JdbcTemplate jdbc;

    private void insertPayment(String sessionId) {
        jdbc.update("""
            insert into service_state
              (session_id, service_name, env, current_version, replicas, deploy_frozen, error_rate, updated_at)
            values (?, 'payment-service', 'prod', 'v1.0.5', 4, false, 0.0600, now() - interval '1 hour')
            """, sessionId);
    }

    @Test
    void update_version_refreshes_error_rate_and_timestamp_together() {
        insertPayment("fv1");
        var before = fleet.find("fv1", "payment-service", "prod").orElseThrow();
        assertThat(before.errorRate()).isEqualByComparingTo("0.0600");

        Instant now = Instant.now();
        fleet.updateVersion("fv1", "payment-service", "prod", "v1.0.4", new BigDecimal("0.0600"), now);

        var after = fleet.find("fv1", "payment-service", "prod").orElseThrow();
        assertThat(after.currentVersion()).isEqualTo("v1.0.4");
        assertThat(after.errorRate()).isEqualByComparingTo("0.0600");
        assertThat(after.updatedAt()).isAfter(before.updatedAt());
    }

    @Test
    void update_replicas_refreshes_error_rate_and_timestamp_together() {
        insertPayment("fr1");
        Instant now = Instant.now();
        fleet.updateReplicas("fr1", "payment-service", "prod", 5, new BigDecimal("0.0030"), now);

        var after = fleet.find("fr1", "payment-service", "prod").orElseThrow();
        assertThat(after.replicas()).isEqualTo(5);
        assertThat(after.errorRate()).isEqualByComparingTo("0.0030");
    }

    @Test
    void updates_do_not_cross_sessions() {
        insertPayment("fx1");
        insertPayment("fx2");
        fleet.updateVersion("fx1", "payment-service", "prod", "v1.0.4", BigDecimal.ZERO, Instant.now());
        assertThat(fleet.find("fx2", "payment-service", "prod").orElseThrow().currentVersion())
            .isEqualTo("v1.0.5");
        assertThat(fleet.findAll("fx1")).hasSize(1);
        assertThat(fleet.findAll("fx2")).hasSize(1);
    }
}
