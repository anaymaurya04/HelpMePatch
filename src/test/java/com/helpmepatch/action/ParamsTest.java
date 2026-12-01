package com.helpmepatch.action;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParamsTest {
    @Test
    void require_string_rejects_blank_and_non_string() {
        assertThat(Params.requireString(Map.of("service", "payment-service"), "service"))
            .isEqualTo("payment-service");
        assertThatThrownBy(() -> Params.requireString(Map.of("service", " "), "service"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Params.requireString(Map.of("service", 7), "service"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void require_int_accepts_numbers_and_numeric_strings() {
        assertThat(Params.requireInt(Map.of("replicas", 5), "replicas")).isEqualTo(5);
        assertThat(Params.requireInt(Map.of("replicas", "6"), "replicas")).isEqualTo(6);
        assertThatThrownBy(() -> Params.requireInt(Map.of("replicas", "six"), "replicas"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void require_enum_is_exact() {
        assertThat(Params.requireEnum(Map.of("env", "prod"), "env", "prod", "staging"))
            .isEqualTo("prod");
        assertThatThrownBy(() -> Params.requireEnum(Map.of("env", "PROD"), "env", "prod", "staging"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void as_map_rejects_other_types() {
        assertThat(Params.asMap(Map.of("a", 1), "guard")).containsEntry("a", 1);
        assertThatThrownBy(() -> Params.asMap("x", "guard"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
