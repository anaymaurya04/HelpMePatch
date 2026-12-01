package com.helpmepatch.repo;

import com.helpmepatch.domain.IncidentEvent;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public class IncidentEventRepository {
    private static final RowMapper<IncidentEvent> ROW = (rs, i) -> new IncidentEvent(
        rs.getLong("id"),
        rs.getString("session_id"),
        rs.getString("kind"),
        rs.getString("service_name"),
        rs.getString("severity"),
        rs.getString("message"),
        rs.getString("step_key"),
        JdbcTime.toInstant(rs, "created_at"));

    private final NamedParameterJdbcTemplate jdbc;

    public IncidentEventRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String sessionId, String kind, String service, String severity,
                       String message, String stepKey, Instant createdAt) {
        jdbc.update("""
                insert into incident_events
                  (session_id, kind, service_name, severity, message, step_key, created_at)
                values
                  (:sid, :kind, :service, :severity, :message, :stepKey, :createdAt)
                on conflict (session_id, step_key) do nothing
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("kind", kind)
                    .addValue("service", service)
                    .addValue("severity", severity)
                    .addValue("message", message)
                    .addValue("stepKey", stepKey)
                    .addValue("createdAt", JdbcTime.toDb(createdAt)));
    }

    public boolean exists(String sessionId, String stepKey) {
        Integer count = jdbc.queryForObject("""
                select count(*) from incident_events
                where session_id = :sid and step_key = :stepKey
                """,
                new MapSqlParameterSource("sid", sessionId).addValue("stepKey", stepKey),
                Integer.class);
        return count != null && count > 0;
    }

    public List<IncidentEvent> findRecent(String sessionId, int limit) {
        return jdbc.query("""
                select * from incident_events
                where session_id = :sid
                order by created_at desc, id desc
                limit :limit
                """,
                new MapSqlParameterSource("sid", sessionId).addValue("limit", limit),
                ROW);
    }
}
