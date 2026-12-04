package com.helpmepatch.policy;

import com.helpmepatch.action.ActionRegistry;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PolicyLoaderTest {
    private final ActionRegistry actions = mock(ActionRegistry.class);
    private final PolicyLoader loader = new PolicyLoader(actions, new PredicateRegistry());

    PolicyLoaderTest() {
        when(actions.enabledNames()).thenReturn(Set.of(
            "get_status", "get_metrics", "list_deploys", "correlate_changes",
            "deploy", "rollback", "rollback_shop", "get_shop_metrics",
            "scale", "post_status_update", "page_oncall"));
    }

    private PolicyConfig parse(String yaml) {
        return loader.parse(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void loads_eleven_rules_in_order() {
        assertThat(loader.load().rules()).extracting(PolicyRule::id).containsExactly(
            "allow-reads", "freeze-block", "rollback", "local-shop-rollback", "freeze-toggle", "prod-deploy",
            "non-prod-deploy", "scale-over-limit", "scale", "page-oncall", "status-update");
    }

    @Test
    void rejects_unknown_predicate() {
        assertThatThrownBy(() -> parse("""
            version: 3.0
            rules:
              - id: bad
                actions: [deploy]
                when: [not_a_predicate]
                effect: ALLOW
            """))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("unknown predicate");
    }

    @Test
    void rejects_unknown_role() {
        assertThatThrownBy(() -> parse("""
            version: 3.0
            rules:
              - id: bad
                actions: [deploy]
                effects: { intern: ALLOW }
            """))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("unknown role");
    }

    @Test
    void rejects_unknown_action() {
        assertThatThrownBy(() -> parse("""
            version: 3.0
            rules:
              - id: bad
                actions: [nuke]
                effect: ALLOW
            """))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("unknown action");
    }
}
