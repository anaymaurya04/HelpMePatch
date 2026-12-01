package com.helpmepatch.repo;

import com.helpmepatch.domain.Deploy;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class DeployRepository {
    private static final RowMapper<Deploy> ROW = (rs, i) -> new Deploy(
        rs.getLong("id"),
        rs.getString("session_id"),
        rs.getString("service_name"),
        rs.getString("env"),
        rs.getString("version"),
        rs.getString("kind"),
        rs.getBoolean("healthy"),
        rs.getString("changelog"),
        JdbcTime.toInstant(rs, "deployed_at"),
        rs.getString("step_key"));

    private final NamedParameterJdbcTemplate jdbc;

    public DeployRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Deploy> findRecent(String sessionId, String service, String env, int limit) {
        return jdbc.query("""
                select * from deploys
                where session_id = :sid and service_name = :service and env = :env
                order by deployed_at desc, id desc
                limit :limit
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env)
                    .addValue("limit", limit),
                ROW);
    }

    public Optional<Deploy> findLatest(String sessionId, String service, String env) {
        return findRecent(sessionId, service, env, 1).stream().findFirst();
    }

    public Optional<Deploy> findLatestHealthyNotCurrent(String sessionId, String service,
                                                        String env, String currentVersion) {
        return jdbc.query("""
                select * from deploys
                where session_id = :sid and service_name = :service and env = :env
                  and healthy = true and version <> :current
                order by deployed_at desc, id desc
                limit 1
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env)
                    .addValue("current", currentVersion),
                ROW).stream().findFirst();
    }

    public void insert(String sessionId, String service, String env, String version,
                       String kind, boolean healthy, String changelog,
                       String stepKey, Instant deployedAt) {
        jdbc.update("""
                insert into deploys
                  (session_id, service_name, env, version, kind, healthy, changelog, step_key, deployed_at)
                values
                  (:sid, :service, :env, :version, :kind, :healthy, :changelog, :stepKey, :deployedAt)
                on conflict (session_id, step_key) do nothing
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env)
                    .addValue("version", version)
                    .addValue("kind", kind)
                    .addValue("healthy", healthy)
                    .addValue("changelog", changelog)
                    .addValue("stepKey", stepKey)
                    .addValue("deployedAt", JdbcTime.toDb(deployedAt)));
    }
}
