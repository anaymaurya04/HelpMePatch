package com.helpmepatch.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class FleetControllerIT extends PostgresIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private String switchRole(String role, String token) throws Exception {
        var request = post("/api/auth/switch-role")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("role", role)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        String body = mvc.perform(request)
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("token").asText();
    }

    private String listFleet(String token) throws Exception {
        String body = mvc.perform(get("/api/fleet")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("items").toString();
    }

    @Test
    void fleet_returns_effective_metrics() throws Exception {
        String authBody = mvc.perform(post("/api/auth/switch-role")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("role", "engineer"))))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String token = json.readTree(authBody).get("token").asText();

        String body = mvc.perform(get("/api/fleet")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        var items = json.readTree(body).get("items");
        assertThat(items).hasSize(4);

        var payment = java.util.stream.StreamSupport.stream(items.spliterator(), false)
            .filter(item -> "payment-service".equals(item.get("service").asText())
                && "prod".equals(item.get("env").asText()))
            .findFirst().orElseThrow();
        assertThat(payment.get("error_rate").decimalValue())
            .isGreaterThan(new BigDecimal("0.05"));
        assertThat(payment.get("latency_ms").asInt()).isBetween(400, 460);
        assertThat(payment.get("last_healthy_version").asText()).isEqualTo("v1.0.4");
    }

    @Test
    void only_admin_can_add_and_remove_entries_and_history_is_preserved() throws Exception {
        String engineerToken = switchRole("engineer", null);
        mvc.perform(post("/api/fleet")
                .header("Authorization", "Bearer " + engineerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"service":"auth-service","env":"staging","version":"v2.3.1"}
                    """))
            .andExpect(status().isForbidden());

        String adminToken = switchRole("admin", engineerToken);
        String authBody = mvc.perform(post("/api/auth/switch-role")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("role", "admin")))
                .header("Authorization", "Bearer " + engineerToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String sid = json.readTree(authBody).get("session_id").asText();

        jdbc.update("""
            insert into deploys
              (session_id, service_name, env, version, kind, healthy, changelog, deployed_at)
            values (?, 'auth-service', 'staging', 'v2.3.1', 'DEPLOY', true, 'historical', now())
            """, sid);
        mvc.perform(post("/api/fleet")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"service":"auth-service","env":"staging","version":"v2.3.1"}
                    """))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/fleet")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"service":"auth-service","env":"staging","version":"v2.3.1"}
                    """))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/fleet")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"service":"auth-service","env":"staging","version":"v99.0.0"}
                    """))
            .andExpect(status().isNotFound());

        String otherAdminToken = switchRole("admin", null);
        assertThat(json.readTree(listFleet(otherAdminToken))).hasSize(4);
        mvc.perform(delete("/api/fleet/auth-service/staging")
                .header("Authorization", "Bearer " + otherAdminToken))
            .andExpect(status().isNotFound());

        mvc.perform(delete("/api/fleet/auth-service/staging")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("""
            select count(*) from deploys
            where session_id = ? and service_name = 'auth-service' and env = 'staging'
            """, Integer.class, sid)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            select count(*) from audit_log
            where session_id = ? and event_type = 'FLEET_ENTRY_REMOVED'
            """, Integer.class, sid)).isEqualTo(1);
    }

    @Test
    void removing_the_last_entry_stays_empty_until_demo_reset() throws Exception {
        String token = switchRole("admin", null);
        String sid = mvc.perform(post("/api/auth/switch-role")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("role", "admin")))
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String sessionId = json.readTree(sid).get("session_id").asText();

        var items = json.readTree(listFleet(token));
        for (var item : items) {
            mvc.perform(delete("/api/fleet/{service}/{env}",
                    item.get("service").asText(), item.get("env").asText())
                    .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        }
        assertThat(json.readTree(listFleet(token))).hasSize(0);

        String switchedToken = switchRole("admin", token);
        assertThat(json.readTree(listFleet(switchedToken))).hasSize(0);
        mvc.perform(post("/api/session/reset")
                .header("Authorization", "Bearer " + switchedToken))
            .andExpect(status().isOk());
        assertThat(json.readTree(listFleet(switchedToken))).hasSize(4);
        assertThat(jdbc.queryForObject(
            "select count(*) from service_state where session_id = ?",
            Integer.class, sessionId)).isEqualTo(4);
    }

    @Test
    void delete_is_blocked_while_a_run_references_the_entry() throws Exception {
        String token = switchRole("admin", null);
        String roleBody = mvc.perform(post("/api/auth/switch-role")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("role", "admin")))
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String sessionId = json.readTree(roleBody).get("session_id").asText();
        String runId = UUID.randomUUID().toString();
        jdbc.update("""
            insert into runs
              (id, session_id, goal, actor, role, via, source, status,
               plan_json, verdicts_json, created_at, updated_at)
            values (?, ?, 'test', 'test', 'admin', 'MANUAL', 'MANUAL', 'AWAITING_APPROVAL',
                    '{}'::jsonb, '{}'::jsonb, now(), now())
            """, runId, sessionId);
        jdbc.update("""
            insert into run_steps
              (id, session_id, run_id, step_index, action, params_json, verdict, status,
               idempotency_key)
            values (?, ?, ?, 0, 'deploy',
                    '{"service":"payment-service","env":"prod"}'::jsonb,
                    'ALLOW', 'PENDING', ?)
            """, UUID.randomUUID().toString(), sessionId, runId, runId + ":0");

        mvc.perform(delete("/api/fleet/payment-service/prod")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isConflict());
    }
}
