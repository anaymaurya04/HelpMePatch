package com.helpmepatch.action;

import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EventActionsIT extends PostgresIT {
    @Autowired SeedService seed;
    @Autowired ActionRegistry registry;
    @Autowired JdbcTemplate jdbc;

    private Ctx ctx() {
        return new Ctx("e1", "run-e1", "step-0", 0, false);
    }

    @Test
    void status_update_is_idempotent_and_retractable() {
        seed.seedIfEmpty("e1");
        var action = registry.get("post_status_update").orElseThrow();
        var params = Map.<String, Object>of(
            "message", "Rolled back payment-service", "severity", "INFO", "service", "payment-service");
        action.execute(ctx(), params, "run-e1:0");
        action.execute(ctx(), params, "run-e1:0");
        assertThat(jdbc.queryForObject(
            "select count(*) from incident_events where session_id='e1' and step_key='run-e1:0'", Integer.class))
            .isEqualTo(1);
        action.compensate(ctx(), params, Map.of(), "run-e1:0:comp");
        assertThat(jdbc.queryForObject(
            "select kind from incident_events where session_id='e1' and step_key='run-e1:0:comp'", String.class))
            .isEqualTo("RETRACTION");
        assertThat(jdbc.queryForObject(
            "select message from incident_events where session_id='e1' and step_key='run-e1:0:comp'", String.class))
            .isEqualTo("RETRACTED: Rolled back payment-service");
    }

    @Test
    void status_update_validates_message_and_severity() {
        seed.seedIfEmpty("e1");
        var action = registry.get("post_status_update").orElseThrow();
        assertThat(action.check(ctx(), Map.of("message", " ", "severity", "INFO")).ok()).isFalse();
        assertThat(action.check(ctx(), Map.of("message", "hi", "severity", "FATAL")).ok()).isFalse();
        assertThat(action.check(ctx(), Map.of("message", "hi", "severity", "WARN")).ok()).isTrue();
    }

    @Test
    void page_oncall_is_not_compensable_and_records_a_page() {
        seed.seedIfEmpty("e1");
        var action = registry.get("page_oncall").orElseThrow();
        assertThat(action.compensable()).isFalse();
        var params = Map.<String, Object>of(
            "service", "payment-service", "message", "paging on-call");
        assertThat(action.execute(ctx(), params, "run-e1:1").ok()).isTrue();
        assertThat(action.execute(ctx(), params, "run-e1:1").ok()).isTrue();
        assertThat(jdbc.queryForObject(
            "select kind from incident_events where session_id='e1' and step_key='run-e1:1'", String.class))
            .isEqualTo("PAGE");
        assertThat(action.compensate(ctx(), params, Map.of(), "run-e1:1:comp").ok()).isFalse();
    }
}
