package com.helpmepatch.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class FleetControllerIT extends PostgresIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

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
}
