package com.helpmepatch.shop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@Service
public class ShopProbeService {
    private static final int REQUESTS = 100;
    private static final byte[] LOGIN_BODY =
        "{\"email\":\"demo@helpmepatch.local\"}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] ORDER_BODY =
        "{\"items\":[{\"sku\":\"TEE-01\",\"qty\":1}]}"
            .getBytes(StandardCharsets.UTF_8);

    private final ShopProxyService proxy;
    private final ShopRuntimeManager runtime;
    private final ObjectMapper mapper;

    public ShopProbeService(ShopProxyService proxy, ShopRuntimeManager runtime,
                           ObjectMapper mapper) {
        this.proxy = proxy;
        this.runtime = runtime;
        this.mapper = mapper;
    }

    public ShopProbeResult run(String sessionId, ShopRequestSource source) {
        if (source != ShopRequestSource.probe && source != ShopRequestSource.verification) {
            throw new IllegalArgumentException("Probe source is not allowed");
        }
        String sampleId = UUID.randomUUID().toString();
        String releaseSha = runtime.currentSha();
        ShopResponse login = proxy.forward(sessionId, source, sampleId,
            "POST", "/api/auth/login", LOGIN_BODY, null);
        if (login.status() != 200) {
            throw new ShopRuntimeException("Probe could not create a mock-shop session (HTTP "
                + login.status() + ")");
        }
        String token;
        try {
            JsonNode result = mapper.readTree(login.body());
            token = result.path("token").asText();
        } catch (Exception e) {
            throw new ShopRuntimeException("Probe received an invalid shop login response", e);
        }
        if (!token.matches("[0-9a-fA-F-]{36}")) {
            throw new ShopRuntimeException("Probe received an invalid shop login token");
        }

        int failures = 0;
        for (int i = 0; i < REQUESTS; i++) {
            ShopResponse response = proxy.forward(sessionId, source, sampleId,
                "POST", "/api/orders", ORDER_BODY, token);
            if (response.status() >= 400) {
                failures++;
            }
        }
        BigDecimal rate = BigDecimal.valueOf(failures)
            .divide(BigDecimal.valueOf(REQUESTS), 4, RoundingMode.HALF_UP);
        return new ShopProbeResult(sampleId, REQUESTS, failures, rate, releaseSha);
    }
}
