package com.helpmepatch.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.test.Fixtures;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class SseAuthIT extends PostgresIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired RunRepository runs;

    private JsonNode switchRole(String role) throws Exception {
        String body = mvc.perform(post("/api/auth/switch-role")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("role", role))))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    @Test
    void events_accepts_a_query_token() throws Exception {
        var auth = switchRole("engineer");
        String sid = auth.get("session_id").asText();
        var run = Fixtures.run(runs, json, sid, "run-" + sid);

        mvc.perform(get("/api/runs/{id}/events", run.id())
                .param("t", auth.get("token").asText()))
            .andExpect(status().isOk())
            .andExpect(request().asyncStarted());
    }

    @Test
    void events_rejects_a_missing_token() throws Exception {
        var auth = switchRole("engineer");
        String sid = auth.get("session_id").asText();
        var run = Fixtures.run(runs, json, sid, "run-" + sid);

        mvc.perform(get("/api/runs/{id}/events", run.id()))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void query_token_is_rejected_on_non_sse_endpoints() throws Exception {
        var auth = switchRole("engineer");

        mvc.perform(get("/api/fleet").param("t", auth.get("token").asText()))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void events_rejects_another_sessions_run() throws Exception {
        var owner = switchRole("engineer");
        var other = switchRole("engineer");
        var run = Fixtures.run(runs, json, owner.get("session_id").asText(),
            "run-" + owner.get("session_id").asText());

        MvcResult result = mvc.perform(get("/api/runs/{id}/events", run.id())
                .param("t", other.get("token").asText()))
            .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
    }
}
