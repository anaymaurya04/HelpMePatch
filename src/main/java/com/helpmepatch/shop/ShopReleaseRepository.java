package com.helpmepatch.shop;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class ShopReleaseRepository {
    private final JdbcTemplate jdbc;

    public ShopReleaseRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String sha, boolean healthy, String source) {
        jdbc.update("""
            INSERT INTO shop_releases (release_sha, healthy, source, verified_at)
            VALUES (?, ?, ?, CASE WHEN ? THEN now() ELSE NULL END)
            ON CONFLICT (release_sha) DO NOTHING
            """, sha, healthy, source, healthy);
    }

    public void markHealthy(String sha) {
        int updated = jdbc.update("""
            UPDATE shop_releases
            SET healthy = TRUE, verified_at = now()
            WHERE release_sha = ?
            """, sha);
        if (updated != 1) {
            throw new IllegalStateException("Shop release is not recorded: " + sha);
        }
    }

    public Optional<String> latestHealthy() {
        return jdbc.query("""
            SELECT release_sha FROM shop_releases
            WHERE healthy = TRUE
            ORDER BY created_at DESC, release_sha DESC
            LIMIT 1
            """, rs -> rs.next() ? Optional.of(rs.getString(1).trim()) : Optional.empty());
    }

    public boolean isHealthy(String sha) {
        Boolean healthy = jdbc.query("""
            SELECT healthy FROM shop_releases WHERE release_sha = ?
            """, rs -> rs.next() ? rs.getBoolean(1) : null, sha);
        return Boolean.TRUE.equals(healthy);
    }

    public Optional<String> sourceOf(String sha) {
        return jdbc.query("""
            SELECT source FROM shop_releases WHERE release_sha = ?
            """, rs -> rs.next() ? Optional.of(rs.getString(1)) : Optional.empty(), sha);
    }
}
