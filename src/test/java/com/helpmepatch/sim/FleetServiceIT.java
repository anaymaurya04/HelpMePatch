package com.helpmepatch.sim;

import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class FleetServiceIT extends PostgresIT {
    @Autowired SeedService seed;
    @Autowired FleetService fleet;

    @Test
    void seeded_matrix_has_expected_last_healthy_versions() {
        seed.seedIfEmpty("fleet1");
        var items = fleet.list("fleet1");
        assertThat(items).hasSize(4);
        assertThat(items).filteredOn(i -> i.serviceName().equals("payment-service") && i.env().equals("prod"))
            .singleElement().satisfies(i -> {
                assertThat(i.currentVersion()).isEqualTo("v1.0.5");
                assertThat(i.lastHealthyVersion()).isEqualTo("v1.0.4");
                assertThat(i.replicas()).isEqualTo(4);
                assertThat(i.deployFrozen()).isFalse();
                assertThat(i.errorRate()).isGreaterThan(new java.math.BigDecimal("0.05"));
            });
        assertThat(fleet.lastHealthyVersion("fleet1", "auth-service", "prod")).contains("v2.3.0");
        assertThat(fleet.lastHealthyVersion("fleet1", "payment-service", "staging")).isEmpty();
    }

    @Test
    void snapshot_contains_only_planner_fields() {
        seed.seedIfEmpty("fleet2");
        var snapshot = fleet.snapshot("fleet2");
        assertThat(snapshot).hasSize(4);
        var payment = snapshot.stream()
            .filter(s -> s.service().equals("payment-service") && s.env().equals("prod"))
            .findFirst().orElseThrow();
        assertThat(payment.knownVersions()).extracting(FleetSnapshot.KnownVersion::version)
            .contains("v1.0.3", "v1.0.4", "v1.0.5", "v2.1.0", "v2.2.0-faulty");
        assertThat(payment.currentVersion()).isEqualTo("v1.0.5");
        assertThat(payment.effectiveErrorRate()).isNotNull();
    }
}
