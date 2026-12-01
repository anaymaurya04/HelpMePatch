package com.helpmepatch.repo;

import com.helpmepatch.domain.ChaosConfig;
import com.helpmepatch.domain.FaultMode;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class ChaosRepository {
    private static final RowMapper<ChaosConfig> ROW = (rs, i) -> new ChaosConfig(
        rs.getString("session_id"),
        rs.getString("action_name"),
        FaultMode.valueOf(rs.getString("fault_mode")),
        rs.getInt("remaining_failures"),
        rs.getInt("delay_ms"));

    private final NamedParameterJdbcTemplate jdbc;

    public ChaosRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ChaosConfig> find(String sessionId, String action) {
        return jdbc.query("""
                select * from chaos_config where session_id = :sid and action_name = :action
                """,
                new MapSqlParameterSource("sid", sessionId).addValue("action", action),
                ROW).stream().findFirst();
    }

    public void upsert(ChaosConfig config) {
        jdbc.update("""
                insert into chaos_config (session_id, action_name, fault_mode, remaining_failures, delay_ms)
                values (:sid, :action, :mode, :remaining, :delay)
                on conflict (session_id, action_name) do update
                set fault_mode = excluded.fault_mode,
                    remaining_failures = excluded.remaining_failures,
                    delay_ms = excluded.delay_ms
                """,
                new MapSqlParameterSource("sid", config.sessionId())
                    .addValue("action", config.actionName())
                    .addValue("mode", config.faultMode().name())
                    .addValue("remaining", config.remainingFailures())
                    .addValue("delay", config.delayMs()));
    }

    public boolean decrement(String sessionId, String action) {
        int rows = jdbc.update("""
                update chaos_config
                set remaining_failures = remaining_failures - 1
                where session_id = :sid and action_name = :action and remaining_failures > 0
                """,
                new MapSqlParameterSource("sid", sessionId).addValue("action", action));
        return rows == 1;
    }

    public List<ChaosConfig> list(String sessionId) {
        return jdbc.query("""
                select * from chaos_config where session_id = :sid order by action_name
                """,
                new MapSqlParameterSource("sid", sessionId), ROW);
    }

    public void deleteSession(String sessionId) {
        jdbc.update("delete from chaos_config where session_id = :sid",
            new MapSqlParameterSource("sid", sessionId));
    }
}
