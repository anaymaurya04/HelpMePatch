package com.helpmepatch.repo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.Source;
import com.helpmepatch.domain.Via;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class RunRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final RowMapper<Run> row;

    public RunRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.row = (rs, i) -> new Run(
            rs.getString("id"),
            rs.getString("session_id"),
            rs.getString("goal"),
            rs.getString("actor"),
            rs.getString("role"),
            Via.valueOf(rs.getString("via")),
            Source.valueOf(rs.getString("source")),
            RunStatus.valueOf(rs.getString("status")),
            rs.getString("outcome"),
            rs.getString("approved_by"),
            rs.getString("approver_role"),
            readTree(rs.getString("plan_json")),
            readTree(rs.getString("verdicts_json")),
            JdbcTime.toInstant(rs, "created_at"),
            JdbcTime.toInstant(rs, "updated_at"));
    }

    private JsonNode readTree(String json) {
        try {
            return json == null ? null : mapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalArgumentException("cannot deserialize run JSON", e);
        }
    }

    public void insert(Run run) {
        jdbc.update("""
                insert into runs
                  (id, session_id, goal, actor, role, via, source, status, outcome,
                   approved_by, approver_role, plan_json, verdicts_json, created_at, updated_at)
                values
                  (:id, :sid, :goal, :actor, :role, :via, :source, :status, :outcome,
                   :approvedBy, :approverRole, cast(:plan as jsonb), cast(:verdicts as jsonb),
                   :createdAt, :updatedAt)
                """,
                params(run)
                    .addValue("plan", Jsonb.write(mapper, run.plan()))
                    .addValue("verdicts", Jsonb.write(mapper, run.verdicts())));
    }

    private MapSqlParameterSource params(Run run) {
        return new MapSqlParameterSource("id", run.id())
            .addValue("sid", run.sessionId())
            .addValue("goal", run.goal())
            .addValue("actor", run.actor())
            .addValue("role", run.role())
            .addValue("via", run.via().name())
            .addValue("source", run.source().name())
            .addValue("status", run.status().name())
            .addValue("outcome", run.outcome())
            .addValue("approvedBy", run.approvedBy())
            .addValue("approverRole", run.approverRole())
            .addValue("createdAt", JdbcTime.toDb(run.createdAt()))
            .addValue("updatedAt", JdbcTime.toDb(run.updatedAt()));
    }

    public Optional<Run> findById(String sessionId, String runId) {
        return jdbc.query("select * from runs where id = :id and session_id = :sid",
            new MapSqlParameterSource("id", runId).addValue("sid", sessionId), row)
            .stream().findFirst();
    }

    public List<Run> listBySession(String sessionId, int limit) {
        return jdbc.query("""
                select * from runs where session_id = :sid
                order by created_at desc, id desc
                limit :limit
                """,
                new MapSqlParameterSource("sid", sessionId).addValue("limit", limit), row);
    }

    public boolean transition(String runId, String sessionId, RunStatus from, RunStatus to) {
        int rows = jdbc.update("""
                update runs set status = :to, updated_at = now()
                where id = :id and session_id = :sid and status = :from
                """,
                new MapSqlParameterSource("id", runId)
                    .addValue("sid", sessionId)
                    .addValue("from", from.name())
                    .addValue("to", to.name()));
        return rows == 1;
    }

    public boolean approve(String runId, String sessionId, String actor, String role) {
        int rows = jdbc.update("""
                update runs
                set status = 'APPROVED', approved_by = :actor, approver_role = :role, updated_at = now()
                where id = :id and session_id = :sid and status = 'AWAITING_APPROVAL'
                """,
                new MapSqlParameterSource("id", runId)
                    .addValue("sid", sessionId)
                    .addValue("actor", actor)
                    .addValue("role", role));
        return rows == 1;
    }

    public boolean updateOutcome(String runId, String outcome) {
        int rows = jdbc.update("update runs set outcome = :outcome, updated_at = now() where id = :id",
            new MapSqlParameterSource("id", runId).addValue("outcome", outcome));
        return rows == 1;
    }

    public boolean updateVerdicts(String runId, String sessionId, JsonNode verdicts) {
        int rows = jdbc.update("""
                update runs set verdicts_json = cast(:verdicts as jsonb), updated_at = now()
                where id = :id and session_id = :sid
                """,
            new MapSqlParameterSource("id", runId)
                .addValue("sid", sessionId)
                .addValue("verdicts", Jsonb.write(mapper, verdicts)));
        return rows == 1;
    }

    public List<Run> findByStatus(RunStatus status) {
        return jdbc.query("select * from runs where status = :status",
            new MapSqlParameterSource("status", status.name()), row);
    }

    public boolean hasActiveFleetUse(String sessionId, String service, String env) {
        Boolean active = jdbc.queryForObject("""
                select exists (
                  select 1
                  from runs r
                  join run_steps s on s.run_id = r.id
                  where r.session_id = :sid
                    and r.status in ('PLANNED', 'AWAITING_APPROVAL', 'APPROVED',
                                     'RUNNING', 'COMPENSATING')
                    and s.params_json ->> 'service' = :service
                    and s.params_json ->> 'env' = :env
                )
                """,
                new MapSqlParameterSource("sid", sessionId)
                    .addValue("service", service)
                    .addValue("env", env),
                Boolean.class);
        return Boolean.TRUE.equals(active);
    }
}
