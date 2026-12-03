package com.helpmepatch.repo;

import com.helpmepatch.domain.ServiceState;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class FleetRepository {
    private static final RowMapper<ServiceState> ROW = (rs, i) -> new ServiceState(
        rs.getString("session_id"),
        rs.getString("service_name"),
        rs.getString("env"),
        rs.getString("current_version"),
        rs.getInt("replicas"),
        rs.getBoolean("deploy_frozen"),
        rs.getBigDecimal("error_rate"),
        JdbcTime.toInstant(rs, "updated_at"));

    private final NamedParameterJdbcTemplate jdbc;

    public FleetRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ServiceState> find(String sessionId, String service, String env) {
        return jdbc.query("""
                select * from service_state
                where session_id = :sid and service_name = :service and env = :env
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env),
                ROW).stream().findFirst();
    }

    public List<ServiceState> findAll(String sessionId) {
        return jdbc.query("""
                select * from service_state where session_id = :sid
                order by service_name, env
                """,
                new MapSqlParameterSource("sid", sessionId), ROW);
    }

    public boolean insert(String sessionId, String service, String env, String version,
                          BigDecimal errorRate, Instant now) {
        int rows = jdbc.update("""
                insert into service_state
                  (session_id, service_name, env, current_version, replicas,
                   deploy_frozen, error_rate, updated_at)
                values
                  (:sid, :service, :env, :version, 1, false, :rate, :now)
                on conflict (session_id, service_name, env) do nothing
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env)
                    .addValue("version", version)
                    .addValue("rate", errorRate)
                    .addValue("now", JdbcTime.toDb(now)));
        return rows == 1;
    }

    public boolean delete(String sessionId, String service, String env) {
        int rows = jdbc.update("""
                delete from service_state
                where session_id = :sid and service_name = :service and env = :env
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env));
        return rows == 1;
    }

    public boolean updateVersion(String sessionId, String service, String env,
                                 String version, BigDecimal startErrorRate, Instant now) {
        int rows = jdbc.update("""
                update service_state
                set current_version = :version, error_rate = :rate, updated_at = :now
                where session_id = :sid and service_name = :service and env = :env
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env)
                    .addValue("version", version)
                    .addValue("rate", startErrorRate)
                    .addValue("now", JdbcTime.toDb(now)));
        return rows == 1;
    }

    public boolean updateReplicas(String sessionId, String service, String env,
                                  int replicas, BigDecimal startErrorRate, Instant now) {
        int rows = jdbc.update("""
                update service_state
                set replicas = :replicas, error_rate = :rate, updated_at = :now
                where session_id = :sid and service_name = :service and env = :env
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env)
                    .addValue("replicas", replicas)
                    .addValue("rate", startErrorRate)
                    .addValue("now", JdbcTime.toDb(now)));
        return rows == 1;
    }
}
