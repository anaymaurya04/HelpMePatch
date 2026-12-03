package com.helpmepatch.audit;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CanonicalJsonTest {
    private final CanonicalJson canonical = new CanonicalJson();

    @Test
    void sorts_map_keys_and_has_no_whitespace() {
        String json = canonical.write(Map.of("b", 2, "a", 1,
            "nested", Map.of("z", 1, "y", 2)));
        assertThat(json).isEqualTo("{\"a\":1,\"b\":2,\"nested\":{\"y\":2,\"z\":1}}");
    }

    @Test
    void is_stable_for_the_same_value() {
        Map<String, Object> value = Map.of("z", 1, "a", Map.of("b", 2, "c", 3));
        assertThat(canonical.write(value)).isEqualTo(canonical.write(value));
    }

    @Test
    void serializes_instants_as_iso_strings() {
        assertThat(canonical.write(Map.of("at", Instant.parse("2026-12-01T00:00:00Z"))))
            .isEqualTo("{\"at\":\"2026-12-01T00:00:00Z\"}");
    }
}
