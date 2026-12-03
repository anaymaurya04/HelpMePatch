package com.helpmepatch.planner;

import com.helpmepatch.test.FakeClock;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlanCacheTest {
    private final FakeClock clock = new FakeClock(Instant.parse("2026-12-03T00:00:00Z"));
    private final PlanCache cache = new PlanCache(clock, 10);

    private PlanProposal proposal() {
        return new PlanProposal("GEMINI", new Plan("x", List.of(), true, "q"), "x", true, "q");
    }

    @Test
    void same_intent_and_fleet_returns_the_cached_plan() {
        cache.put("roll back payment", "h1", proposal());
        assertThat(cache.get("roll back payment", "h1")).isNotNull();
    }

    @Test
    void normalization_ignores_case_and_extra_spaces() {
        cache.put("  Roll   Back Payment ", "h1", proposal());
        assertThat(cache.get("roll back payment", "h1")).isNotNull();
    }

    @Test
    void different_fleet_hash_misses() {
        cache.put("roll back payment", "h1", proposal());
        assertThat(cache.get("roll back payment", "h2")).isNull();
    }

    @Test
    void expired_entry_misses() {
        cache.put("roll back payment", "h1", proposal());
        clock.advanceMillis(11 * 60 * 1000L);
        assertThat(cache.get("roll back payment", "h1")).isNull();
    }

    @Test
    void cache_is_bounded() {
        for (int i = 0; i < 205; i++) {
            cache.put("intent " + i, "h", proposal());
        }
        assertThat(cache.size()).isLessThanOrEqualTo(200);
    }
}
