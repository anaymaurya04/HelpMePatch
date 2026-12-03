package com.helpmepatch.planner;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

class PromptLibraryTest {
    private PlannerSnapshot snapshot() {
        return new PlannerSnapshot(List.of(
            new PlannerSnapshot.ServiceSnapshot("payment-service", "prod", "v1.0.5", "v1.0.4",
                4, false, new BigDecimal("0.0600"),
                List.of(new PlannerSnapshot.VersionInfo("v1.0.4", true),
                    new PlannerSnapshot.VersionInfo("v2.1.0", true)))), "hash");
    }

    @Test
    void schema_lists_exactly_the_nine_actions() {
        var actions = PromptLibrary.responseSchema()
            .path("properties").path("steps").path("items").path("properties")
            .path("action").path("enum");
        Set<String> names = StreamSupport.stream(actions.spliterator(), false)
            .map(node -> node.asText())
            .collect(Collectors.toSet());

        assertThat(names).containsExactlyInAnyOrder(
            "get_status", "get_metrics", "list_deploys", "correlate_changes",
            "deploy", "rollback", "scale", "post_status_update", "page_oncall");
    }

    @Test
    void prompt_contains_no_changelog_or_logs() {
        String prompt = PromptLibrary.userPrompt("roll back payment", snapshot());
        assertThat(prompt).doesNotContain("changelog").doesNotContain("app_logs")
            .doesNotContain("session_id").doesNotContain("actor");
        assertThat(prompt).contains("payment-service").contains("v1.0.4");
    }

    @Test
    void system_prompt_forbids_invented_actions_and_versions() {
        assertThat(PromptLibrary.systemPrompt())
            .contains("Never invent an action")
            .contains("Match versions with or without a leading \"v\"")
            .contains("never invent a version")
            .contains("Output JSON only");
    }
}
