package com.helpmepatch.action;

import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ActionRegistryIT extends PostgresIT {
    @Autowired ActionRegistry registry;

    @Test
    void registers_nine_tier_one_actions() {
        assertThat(registry.enabledNames()).containsExactlyInAnyOrder(
            "get_status", "get_metrics", "list_deploys", "correlate_changes",
            "deploy", "rollback", "scale", "post_status_update", "page_oncall");
    }

    @Test
    void duplicate_names_fail_fast() {
        Action a = mock(Action.class);
        when(a.name()).thenReturn("deploy");
        assertThatThrownBy(() -> new ActionRegistry(List.of(a, a)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Duplicate action name");
    }
}
