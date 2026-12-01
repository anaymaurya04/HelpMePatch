package com.helpmepatch.repo;

import com.helpmepatch.domain.AppLog;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public class LogRepository {
    private static final RowMapper<AppLog> ROW = (rs, i) -> new AppLog(
        rs.getLong("id"),
        rs.getString("session_id"),
        rs.getString("service_name"),
        rs.getString("level"),
        rs.getString("message"),
        JdbcTime.toInstant(rs, "logged_at"));

    private final NamedParameterJdbcTemplate jdbc;

    public LogRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String sessionId, String service, String level, String message, Instant loggedAt) {
        jdbc.update("""
                insert into app_logs (session_id, service_name, level, message, logged_at)
                values (:sid, :service, :level, :message, :loggedAt)
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("level", level)
                    .addValue("message", message)
                    .addValue("loggedAt", JdbcTime.toDb(loggedAt)));
    }

    public List<AppLog> findRecent(String sessionId, String service, int limit) {
        return jdbc.query("""
                select * from app_logs
                where session_id = :sid and service_name = :service
                order by logged_at desc, id desc
                limit :limit
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("limit", limit),
                ROW);
    }

    public List<AppLog> findSince(String sessionId, String service, Instant since, int limit) {
        return jdbc.query("""
                select * from app_logs
                where session_id = :sid and service_name = :service and logged_at >= :since
                order by logged_at desc, id desc
                limit :limit
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("since", JdbcTime.toDb(since))
                    .addValue("limit", limit),
                ROW);
    }
}
