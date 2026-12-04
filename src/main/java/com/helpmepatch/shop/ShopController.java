package com.helpmepatch.shop;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.api.ApiException;
import com.helpmepatch.auth.RequestContext;
import com.helpmepatch.domain.Role;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
public class ShopController {
    private static final Set<String> PRODUCT_SKUS =
        Set.of("TEE-01", "MUG-02", "CAP-03", "STK-04");
    private static final int MAX_QUANTITY = 5;

    private final ShopRuntimeManager runtime;
    private final ShopProxyService proxy;
    private final ShopProbeService probes;
    private final ShopTelemetryService telemetry;
    private final ObjectMapper mapper;

    public ShopController(ShopRuntimeManager runtime, ShopProxyService proxy,
                          ShopProbeService probes, ShopTelemetryService telemetry,
                          ObjectMapper mapper) {
        this.runtime = runtime;
        this.proxy = proxy;
        this.probes = probes;
        this.telemetry = telemetry;
        this.mapper = mapper;
    }

    @GetMapping("/api/shop/state")
    public Map<String, Object> state() {
        Map<String, Object> response = new LinkedHashMap<>(runtime.status());
        response.put("metrics", telemetry.snapshot(
            RequestContext.get().sessionId(), runtime.status()));
        return response;
    }

    @GetMapping("/api/shop/products")
    public ResponseEntity<byte[]> products() {
        return response(proxy.forward(sessionId(), ShopRequestSource.shopper, null,
            "GET", "/api/products", null, null));
    }

    @PostMapping("/api/shop/login")
    public ResponseEntity<byte[]> login(@RequestBody Map<String, Object> body) {
        if (body == null || !body.keySet().equals(Set.of("email"))) {
            throw invalid("Login accepts only an email address.");
        }
        Object rawEmail = body.get("email");
        if (!(rawEmail instanceof String email)
            || email.length() > 254 || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw invalid("Enter a valid demo email address.");
        }
        return response(proxy.forward(sessionId(), ShopRequestSource.shopper, null,
            "POST", "/api/auth/login", bytes(Map.of("email", email)), null));
    }

    @PostMapping("/api/shop/orders")
    public ResponseEntity<byte[]> checkout(
        @RequestHeader("X-Shop-Token") String shopToken,
        @RequestBody Map<String, Object> body) {
        if (body == null || !body.keySet().equals(Set.of("items"))
            || !(body.get("items") instanceof List<?> items)
            || items.isEmpty() || items.size() > 10) {
            throw invalid("A checkout must contain between 1 and 10 item lines.");
        }
        List<Map<String, Object>> normalized = new ArrayList<>();
        for (Object value : items) {
            if (!(value instanceof Map<?, ?> item)
                || !item.keySet().equals(Set.of("sku", "qty"))
                || !(item.get("sku") instanceof String sku)
                || !PRODUCT_SKUS.contains(sku)
                || !(item.get("qty") instanceof Number quantity)
                || quantity.doubleValue() != Math.rint(quantity.doubleValue())
                || quantity.intValue() < 1 || quantity.intValue() > MAX_QUANTITY) {
                throw invalid("Each item must use a catalog SKU and quantity from 1 to 5.");
            }
            normalized.add(Map.of("sku", sku, "qty", quantity.intValue()));
        }
        byte[] requestBody = bytes(Map.of("items", normalized));
        return response(proxy.forward(sessionId(), ShopRequestSource.shopper, null,
            "POST", "/api/orders", requestBody, shopToken));
    }

    @GetMapping("/api/shop/orders/{id}")
    public ResponseEntity<byte[]> order(@PathVariable String id) {
        if (!id.matches("[0-9]{1,18}")) {
            throw invalid("Order ID must contain digits only.");
        }
        return response(proxy.forward(sessionId(), ShopRequestSource.shopper, null,
            "GET", "/api/orders/" + id, null, null));
    }

    @PostMapping("/api/shop/probe")
    public ShopProbeResult probe() {
        return probes.run(sessionId(), ShopRequestSource.probe);
    }

    @PostMapping("/api/shop/reset")
    public Map<String, Object> reset() {
        var context = RequestContext.get();
        if (context.role() != Role.admin) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ADMIN_REQUIRED",
                "Only the admin demo role can reset the local shop incident.", Role.admin);
        }
        Map<String, Object> release = runtime.resetIncident();
        telemetry.clearSession(context.sessionId());
        return release;
    }

    private String sessionId() {
        return RequestContext.get().sessionId();
    }

    private byte[] bytes(Object value) {
        try {
            return mapper.writeValueAsBytes(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not encode local shop request", e);
        }
    }

    private static ResponseEntity<byte[]> response(ShopResponse result) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(result.contentType()));
        headers.set("X-Shop-Module", result.module());
        headers.setCacheControl("no-store");
        return ResponseEntity.status(result.status()).headers(headers).body(result.body());
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SHOP_REQUEST", message, null);
    }
}
