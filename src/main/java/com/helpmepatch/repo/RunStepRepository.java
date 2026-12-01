package com.helpmepatch.repo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.StepStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class RunStepRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final RowMapper<RunStep> row;

    public RunStepRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.row = (rs, i) -> new RunStep(
            rs.getString("id"),
            rs.getString("session_id"),
            rs.getString("run_id"),
            rs.getInt("step_index"),
            rs.getString("action"),
            Jsonb.readMap(mapper, rs.getString("params_json")),
            Jsonb.readMap(mapper, rs.getString("guard_json")),
            rs.getString("verdict"),
            StepStatus.valueOf(rs.getString("status")),
            rs.getString("idempotency_key"),
            Jsonb.readMap(mapper, rs.getString("before_json")),
            Jsonb.readMap(mapper, rs.getString("after_json")),
            Jsonb.readMap(mapper, rs.getString("result_json")),
            rs.getString("error_message"),
            rs.getInt("attempts"));
    }

    public void insertAll(List<RunStep> steps) {
        for (RunStep step : steps) {
            jdbc.update("""
                    insert into run_steps
                      (id, session_id, run_id, step_index, action, params_json, guard_json,
                       verdict, status, idempotency_key, before_json, after_json, result_json,
                       error_message, attempts)
                    values
                      (:id, :sid, :runId, :stepIndex, :action, cast(:params as jsonb), cast(:guard as jsonb),
                       :verdict, :status, :key, null, null, null, null, 0)
                    """,
                    new MapSqlParameterSource("id", step.id())
                        .addValue("sid", step.sessionId())
                        .addValue("runId", step.runId())
                        .addValue("stepIndex", step.stepIndex())
                        .addValue("action", step.action())
                        .addValue("params", Jsonb.write(mapper, step.params()))
                        .addValue("guard", Jsonb.write(mapper, step.guard()))
                        .addValue("verdict", step.verdict())
                        .addValue("status", step.status().name())
                        .addValue("key", step.idempotencyKey()));
        }
    }

    public List<RunStep> findByRun(String runId) {
        return jdbc.query("select * from run_steps where run_id = :runId order by step_index",
            new MapSqlParameterSource("runId", runId), row);
    }

    public Optional<RunStep> findById(String stepId) {
        return jdbc.query("select * from run_steps where id = :id",
            new MapSqlParameterSource("id", stepId), row).stream().findFirst();
    }

    public void updateStatus(String stepId, StepStatus status) {
        jdbc.update("update run_steps set status = :status where id = :id",
            new MapSqlParameterSource("id", stepId).addValue("status", status.name()));
    }

    public void updateBefore(String stepId, Map<String, Object> before) {
        updateJson(stepId, "before_json", before);
    }

    public void updateAfter(String stepId, Map<String, Object> after) {
        updateJson(stepId, "after_json", after);
    }

    public void updateResult(String stepId, Map<String, Object> result) {
        updateJson(stepId, "result_json", result);
    }

    private void updateJson(String stepId, String column, Map<String, Object> value) {
        jdbc.update("update run_steps set " + column + " = cast(:value as jsonb) where id = :id",
            new MapSqlParameterSource("id", stepId).addValue("value", Jsonb.write(mapper, value)));
    }

    public void updateError(String stepId, String error) {
        jdbc.update("update run_steps set error_message = :error where id = :id",
            new MapSqlParameterSource("id", stepId).addValue("error", error));
    }

    public void updateAttempts(String stepId, int attempts) {
        jdbc.update("update run_steps set attempts = :attempts where id = :id",
            new MapSqlParameterSource("id", stepId).addValue("attempts", attempts));
    }
}
