package com.helpmepatch.audit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HashChainTest {
    @Test
    void genesis_is_sha256_of_the_prefix() {
        assertThat(HashChain.genesis("s1"))
            .isEqualTo(HashChain.sha256Hex("HELPMEPATCH:s1"));
    }

    @Test
    void entry_hash_changes_when_one_field_changes() {
        String base = HashChain.entryHash("p", "s", 1, "r", "st", "a",
            "engineer", "INTENT", "RUN_STARTED", "{}");
        String changed = HashChain.entryHash("p", "s", 1, "r", "st", "a",
            "engineer", "INTENT", "RUN_STARTED", "{\"x\":1}");
        assertThat(changed).isNotEqualTo(base);
    }

    @Test
    void null_run_and_step_are_empty_strings() {
        assertThat(HashChain.entryHash("p", "s", 1, null, null, "a", "engineer",
            "INTENT", "TYPE", "{}"))
            .isEqualTo(HashChain.entryHash("p", "s", 1, "", "", "a", "engineer",
                "INTENT", "TYPE", "{}"));
    }
}
