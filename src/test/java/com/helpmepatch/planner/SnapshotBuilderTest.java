package com.helpmepatch.planner;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.FleetSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SnapshotBuilderTest {
    private final ObjectMapper mapper = new ObjectMapper();

    private FleetSnapshot snapshot(String version, String errorRate) {
        return new FleetSnapshot("payment-service", "prod", version, "v1.0.4",
            4, false, new BigDecimal(errorRate),
            List.of(new FleetSnapshot.KnownVersion("v1.0.4", true),
                new FleetSnapshot.KnownVersion("v1.0.5", false)));
    }

    @Test
    void snapshot_contains_only_system_fields() {
        FleetService fleet = mock(FleetService.class);
        when(fleet.snapshot("sn1")).thenReturn(List.of(snapshot("v1.0.5", "0.0600")));

        PlannerSnapshot snap = new SnapshotBuilder(fleet).build("sn1");
        String json = snap.toPromptJson(mapper);

        assertThat(json).doesNotContain("changelog").doesNotContain("\"log\"")
            .doesNotContain("session").doesNotContain("actor");
        assertThat(json).contains("payment-service").contains("v1.0.4");
    }

    @Test
    void hash_changes_after_a_deploy() {
        FleetService fleet = mock(FleetService.class);
        when(fleet.snapshot("s1")).thenReturn(List.of(snapshot("v1.0.5", "0.0600")));
        when(fleet.snapshot("s2")).thenReturn(List.of(snapshot("v2.1.0", "0.0030")));

        SnapshotBuilder builder = new SnapshotBuilder(fleet);
        assertThat(builder.build("s1").hash()).isNotEqualTo(builder.build("s2").hash());
    }

    @Test
    void hash_is_stable_within_the_same_state() {
        FleetService fleet = mock(FleetService.class);
        when(fleet.snapshot("s1")).thenReturn(List.of(snapshot("v1.0.5", "0.0600")));

        SnapshotBuilder builder = new SnapshotBuilder(fleet);
        assertThat(builder.build("s1").hash()).isEqualTo(builder.build("s1").hash());
    }

    @Test
    void hash_ignores_error_rate_noise() {
        FleetService fleet = mock(FleetService.class);
        when(fleet.snapshot("s1")).thenReturn(List.of(snapshot("v1.0.5", "0.0598")));
        when(fleet.snapshot("s2")).thenReturn(List.of(snapshot("v1.0.5", "0.0601")));

        SnapshotBuilder builder = new SnapshotBuilder(fleet);
        assertThat(builder.build("s1").hash()).isEqualTo(builder.build("s2").hash());
    }
}
