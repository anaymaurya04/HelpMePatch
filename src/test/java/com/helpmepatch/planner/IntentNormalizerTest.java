package com.helpmepatch.planner;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IntentNormalizerTest {
    private final PlannerSnapshot snapshot = new PlannerSnapshot(List.of(
        new PlannerSnapshot.ServiceSnapshot("payment-service", "prod", "v1.0.5", "v1.0.4",
            4, false, new BigDecimal("0.0600"), List.of()),
        new PlannerSnapshot.ServiceSnapshot("order-service", "prod", "v3.0.2", "v3.0.1",
            3, false, new BigDecimal("0.0030"), List.of())
    ), "h");

    @Test
    void resolves_short_names_and_defaults_env_to_prod() {
        var n = IntentNormalizer.normalize("roll back payment", snapshot);
        assertThat(n.service()).isEqualTo("payment-service");
        assertThat(n.env()).isEqualTo("prod");
        assertThat(n.kind()).isEqualTo(IntentNormalizer.ROLLBACK);
    }

    @Test
    void detects_staging_and_versions_and_replicas() {
        var n = IntentNormalizer.normalize("scale order to 5", snapshot);
        assertThat(n.replicas()).isEqualTo(5);
        assertThat(n.service()).isEqualTo("order-service");

        var v = IntentNormalizer.normalize("deploy payment v2.1.0 to staging", snapshot);
        assertThat(v.env()).isEqualTo("staging");
        assertThat(v.targetVersion()).isEqualTo("v2.1.0");
    }

    @Test
    void recognizes_preflight_request_with_unprefixed_version() {
        var normalized = IntentNormalizer.normalize(
            "there is a payment version 2.1.0 in staging, check for pre-requisites "
                + "and build the safe implementation plan",
            snapshot);

        assertThat(normalized.service()).isEqualTo("payment-service");
        assertThat(normalized.env()).isEqualTo("staging");
        assertThat(normalized.targetVersion()).isEqualTo("v2.1.0");
        assertThat(normalized.kind()).isEqualTo(IntentNormalizer.INVESTIGATE);
    }

    @Test
    void promotion_uses_destination_environment_not_source_environment() {
        var normalized = IntentNormalizer.normalize(
            "promote payment v2.1.0 from staging to production, after checking prerequisites",
            snapshot);

        assertThat(normalized.env()).isEqualTo("prod");
        assertThat(normalized.targetVersion()).isEqualTo("v2.1.0");
        assertThat(normalized.kind()).isEqualTo("INVESTIGATE_DEPLOY");
    }

    @Test
    void ambiguous_and_unknown_are_reported() {
        assertThat(IntentNormalizer.normalize("deploy payment and order", snapshot).kind())
            .isEqualTo(IntentNormalizer.AMBIGUOUS);
        assertThat(IntentNormalizer.normalize("fix it", snapshot).kind())
            .isEqualTo(IntentNormalizer.UNKNOWN);
    }

    @Test
    void investigation_plus_rollback_is_distinguished() {
        assertThat(IntentNormalizer.normalize(
            "payment errors, investigate and roll back", snapshot).kind())
            .isEqualTo(IntentNormalizer.INVESTIGATE_ROLLBACK);
    }

    @Test
    void recognizes_common_roll_it_back_wording() {
        assertThat(IntentNormalizer.normalize(
            "payment-service is throwing errors in prod, roll it back", snapshot).kind())
            .isEqualTo(IntentNormalizer.INVESTIGATE_ROLLBACK);
    }
}
