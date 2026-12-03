package com.helpmepatch.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class AuthFlowIT extends PostgresIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired FleetService fleet;

    private JsonNode switchRole(String role, String token) throws Exception {
        var request = post("/api/auth/switch-role")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("role", role)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        String body = mvc.perform(request)
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    @Test
    void new_role_creates_a_session_and_seeds_it() throws Exception {
        var response = switchRole("engineer", null);

        assertThat(response.get("token").asText()).isNotBlank();
        String sid = response.get("session_id").asText();
        assertThat(fleet.list(sid)).hasSize(4);
    }

    @Test
    void valid_token_keeps_the_session_when_switching_roles() throws Exception {
        var first = switchRole("engineer", null);
        var second = switchRole("release_lead", first.get("token").asText());

        assertThat(second.get("session_id").asText())
            .isEqualTo(first.get("session_id").asText());
        assertThat(second.get("role").asText()).isEqualTo("release_lead");
    }

    @Test
    void invalid_token_creates_a_new_session() throws Exception {
        var first = switchRole("engineer", null);
        var second = switchRole("engineer", "garbage-token");

        assertThat(second.get("session_id").asText())
            .isNotEqualTo(first.get("session_id").asText());
    }

    @Test
    void protected_endpoint_without_token_is_401() throws Exception {
        mvc.perform(get("/api/fleet"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void protected_endpoint_with_a_valid_token_is_allowed() throws Exception {
        var response = switchRole("engineer", null);
        mvc.perform(get("/api/fleet")
                .header("Authorization", "Bearer " + response.get("token").asText()))
            .andExpect(status().isOk());
    }

    @Test
    void invalid_role_is_400() throws Exception {
        mvc.perform(post("/api/auth/switch-role")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"wizard\"}"))
            .andExpect(status().isBadRequest());
    }
}
