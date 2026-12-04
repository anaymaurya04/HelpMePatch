package com.helpmepatch.shop;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;

@Service
public class ShopProxyService {
    private static final int MAX_REQUEST_BYTES = 16 * 1024;
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final Set<String> MODULES = Set.of("auth", "order", "payment", "shop");

    private final ShopRuntimeManager runtime;
    private final ShopTelemetryService telemetry;
    private final HttpClient client;
    private final int port;

    public ShopProxyService(ShopRuntimeManager runtime, ShopTelemetryService telemetry,
                            @Value("${helpmepatch.shop.port:4100}") int port) {
        this.runtime = runtime;
        this.telemetry = telemetry;
        this.port = port;
        this.client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(700))
            .build();
    }

    public ShopResponse forward(String sessionId, ShopRequestSource source, String sampleId,
                                String method, String path, byte[] body, String demoToken) {
        runtime.currentSha();
        validateTarget(method, path, body);
        String sha = runtime.currentSha();
        long start = System.nanoTime();
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(3));
            if (body == null || body.length == 0) {
                request.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofByteArray(body));
            }
            if (demoToken != null) {
                if (!demoToken.matches("[0-9a-fA-F-]{36}")) {
                    throw new IllegalArgumentException("Invalid shop demo token");
                }
                request.header("X-Demo-Token", demoToken);
            }
            HttpResponse<byte[]> response = client.send(request.build(),
                HttpResponse.BodyHandlers.ofByteArray());
            long latency = elapsedMs(start);
            if (response.body().length > MAX_RESPONSE_BYTES) {
                return recordFailure(sessionId, source, sampleId, method, path, sha,
                    start, "shop response exceeded the size limit");
            }
            String module = response.headers().firstValue("X-Shop-Module")
                .filter(MODULES::contains)
                .orElseGet(() -> moduleFor(path));
            String contentType = response.headers().firstValue("Content-Type")
                .orElse("application/json; charset=utf-8");
            telemetry.record(sessionId, source, sampleId, module, method, path,
                response.statusCode(), latency, sha);
            return new ShopResponse(response.statusCode(), contentType, module,
                response.body(), latency);
        } catch (IOException e) {
            return recordFailure(sessionId, source, sampleId, method, path, sha,
                start, "local shop request failed: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return recordFailure(sessionId, source, sampleId, method, path, sha,
                start, "local shop request was interrupted");
        }
    }

    private ShopResponse recordFailure(String sessionId, ShopRequestSource source,
                                       String sampleId, String method, String path,
                                       String sha, long start, String message) {
        byte[] body = ("{\"error\":\"" + message + "\"}")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        long latency = elapsedMs(start);
        String module = moduleFor(path);
        telemetry.record(sessionId, source, sampleId, module, method, path,
            502, latency, sha);
        return new ShopResponse(502, "application/json; charset=utf-8",
            module, body, latency);
    }

    private static void validateTarget(String method, String path, byte[] body) {
        if (!Set.of("GET", "POST").contains(method)) {
            throw new IllegalArgumentException("Shop proxy method is not allowed");
        }
        if (path == null || path.contains("%") || path.contains("\\")
            || path.contains("..") || path.contains("//")) {
            throw new IllegalArgumentException("Shop proxy path is not allowed");
        }
        boolean valid = path.equals("/api/health") && method.equals("GET")
            || path.equals("/api/products") && method.equals("GET")
            || path.equals("/api/auth/login") && method.equals("POST")
            || path.equals("/api/orders") && method.equals("POST")
            || path.matches("/api/orders/[0-9]{1,18}") && method.equals("GET");
        if (!valid) {
            throw new IllegalArgumentException("Shop proxy route is not allow-listed");
        }
        if (body != null && body.length > MAX_REQUEST_BYTES) {
            throw new IllegalArgumentException("Shop request exceeds the size limit");
        }
    }

    private static String moduleFor(String path) {
        if (path.startsWith("/api/auth")) return "auth";
        if (path.startsWith("/api/orders")) return "order";
        if (path.startsWith("/api/payments")) return "payment";
        return "shop";
    }

    private static long elapsedMs(long start) {
        return Math.max(0, Duration.ofNanos(System.nanoTime() - start).toMillis());
    }
}
