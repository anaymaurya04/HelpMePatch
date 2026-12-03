package com.helpmepatch.repo;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public class SessionRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public SessionRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void deleteSession(String sessionId) {
        deleteAll(sessionId);
    }

    public void deleteAll(String sessionId) {
        MapSqlParameterSource p = new MapSqlParameterSource("sid", sessionId);
        jdbc.update("delete from run_steps where session_id = :sid", p);
        jdbc.update("delete from runs where session_id = :sid", p);
        jdbc.update("delete from audit_log where session_id = :sid", p);
        jdbc.update("delete from chaos_config where session_id = :sid", p);
        jdbc.update("delete from incident_events where session_id = :sid", p);
        jdbc.update("delete from app_logs where session_id = :sid", p);
        jdbc.update("delete from deploys where session_id = :sid", p);
        jdbc.update("delete from service_state where session_id = :sid", p);
    }

    public List<String> findStaleSessions(Instant cutoff) {
        return jdbc.queryForList("""
                select session_id from (
                  select s.session_id,
                         greatest(
                           coalesce(
                             (select max(a.created_at) from audit_log a
                              where a.session_id = s.session_id),
                             to_timestamp(0)
                           ),
                           max(s.updated_at)
                         ) as last_active
                  from service_state s
                  group by s.session_id
                ) t
                where last_active < :cutoff
                """,
                new MapSqlParameterSource("cutoff", JdbcTime.toDb(cutoff)),
                String.class);
    }
}
