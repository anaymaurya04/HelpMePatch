package com.helpmepatch.shop;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class ShopTelemetryService {
    private final JdbcTemplate jdbc;

    public ShopTelemetryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String sessionId, ShopRequestSource source, String sampleId,
                       String module, String method, String path, int status,
                       long latencyMs, String releaseSha) {
        if (releaseSha == null || !releaseSha.matches("[0-9a-f]{40}")) {
            throw new IllegalArgumentException("Invalid shop release identifier");
        }
        String safeModule = switch (module) {
            case "auth", "order", "payment" -> module;
            default -> "shop";
        };
        jdbc.update("""
            INSERT INTO shop_request_events (
                session_id, environment, sample_id, source, module,
                method, path, status, latency_ms, release_sha
            ) VALUES (?, 'prod', ?, ?, ?, ?, ?, ?, ?, ?)
            """, sessionId, sampleId, source.name(), safeModule, method, path,
            status, Math.max(0, latencyMs), releaseSha);
    }

    public ShopMetrics snapshot(String sessionId, Map<String, Object> runtime) {
        Sample shopper = aggregate(sessionId, "shopper", null);
        LatestSample latest = latestSample(sessionId);
        Sample probe = latest == null
            ? Sample.empty()
            : aggregate(sessionId, latest.source(), latest.sampleId());
        return new ShopMetrics(
            String.valueOf(runtime.get("mode")),
            Boolean.TRUE.equals(runtime.get("running")),
            (String) runtime.get("release_sha"),
            (String) runtime.get("last_healthy_sha"),
            shopper.requests(),
            shopper.failures(),
            rate(shopper),
            probe.requests(),
            probe.failures(),
            rate(probe),
            latest == null ? null : latest.source(),
            latest == null ? null : latest.at());
    }

    public void clearSession(String sessionId) {
        jdbc.update("DELETE FROM shop_request_events WHERE session_id = ?", sessionId);
    }

    private Sample aggregate(String sessionId, String source, String sampleId) {
        String sql = sampleId == null ? """
            SELECT COUNT(*) AS requests,
                   COUNT(*) FILTER (WHERE status >= 400) AS failures
            FROM shop_request_events
            WHERE session_id = ? AND environment = 'prod'
              AND source = ? AND path = '/api/orders'
            """ : """
            SELECT COUNT(*) AS requests,
                   COUNT(*) FILTER (WHERE status >= 400) AS failures
            FROM shop_request_events
            WHERE session_id = ? AND environment = 'prod'
              AND source = ? AND path = '/api/orders' AND sample_id = ?
            """;
        Object[] args = sampleId == null
            ? new Object[]{sessionId, source}
            : new Object[]{sessionId, source, sampleId};
        List<Sample> values = jdbc.query(sql, (rs, row) -> new Sample(
            rs.getLong("requests"), rs.getLong("failures")), args);
        return values.isEmpty() ? Sample.empty() : values.get(0);
    }

    private LatestSample latestSample(String sessionId) {
        List<LatestSample> values = jdbc.query("""
            SELECT sample_id, source, occurred_at
            FROM shop_request_events
            WHERE session_id = ?
              AND environment = 'prod'
              AND source IN ('probe', 'verification')
              AND sample_id IS NOT NULL
              AND path = '/api/orders'
            ORDER BY id DESC
            LIMIT 1
            """, (rs, row) -> new LatestSample(rs.getString("sample_id"),
                rs.getString("source"), rs.getTimestamp("occurred_at").toInstant()),
            sessionId);
        return values.isEmpty() ? null : values.get(0);
    }

    private static BigDecimal rate(Sample sample) {
        return sample.requests() == 0 ? null
            : BigDecimal.valueOf(sample.failures())
                .divide(BigDecimal.valueOf(sample.requests()), 4, RoundingMode.HALF_UP);
    }

    private record Sample(long requests, long failures) {
        private static Sample empty() {
            return new Sample(0, 0);
        }
    }

    private record LatestSample(String sampleId, String source, Instant at) {
    }
}
