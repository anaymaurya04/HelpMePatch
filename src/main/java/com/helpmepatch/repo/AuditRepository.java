package com.helpmepatch.repo;

import com.helpmepatch.domain.AuditEntry;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class AuditRepository {
    private static final RowMapper<AuditEntry> ROW = (rs, i) -> new AuditEntry(
        rs.getLong("seq"),
        rs.getString("session_id"),
        rs.getInt("session_seq"),
        rs.getString("run_id"),
        rs.getString("step_id"),
        rs.getString("actor"),
        rs.getString("role"),
        rs.getString("via"),
        rs.getString("event_type"),
        rs.getString("payload_text"),
        rs.getString("prev_hash"),
        rs.getString("entry_hash"),
        JdbcTime.toInstant(rs, "created_at"));

    private final NamedParameterJdbcTemplate jdbc;

    public AuditRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AuditEntry> latest(String sessionId) {
        return jdbc.query("""
                select * from audit_log where session_id = :sid
                order by session_seq desc limit 1
                """,
                new MapSqlParameterSource("sid", sessionId), ROW).stream().findFirst();
    }

    public AuditEntry insert(AuditEntry entry) {
        jdbc.update("""
                insert into audit_log
                  (session_id, session_seq, run_id, step_id, actor, role, via,
                   event_type, payload_text, prev_hash, entry_hash, created_at)
                values
                  (:sid, :seq, :runId, :stepId, :actor, :role, :via,
                   :eventType, :payload, :prevHash, :entryHash, :createdAt)
                """,
                new MapSqlParameterSource("sid", entry.sessionId())
                    .addValue("seq", entry.sessionSeq())
                    .addValue("runId", entry.runId())
                    .addValue("stepId", entry.stepId())
                    .addValue("actor", entry.actor())
                    .addValue("role", entry.role())
                    .addValue("via", entry.via())
                    .addValue("eventType", entry.eventType())
                    .addValue("payload", entry.payloadText())
                    .addValue("prevHash", entry.prevHash())
                    .addValue("entryHash", entry.entryHash())
                    .addValue("createdAt", JdbcTime.toDb(entry.createdAt())));

        AuditEntry persisted = jdbc.query("""
                select seq, created_at from audit_log where session_id = :sid and session_seq = :seq
                """,
                new MapSqlParameterSource("sid", entry.sessionId()).addValue("seq", entry.sessionSeq()),
                (rs, i) -> new AuditEntry(
                    rs.getLong("seq"), entry.sessionId(), entry.sessionSeq(), entry.runId(),
                    entry.stepId(), entry.actor(), entry.role(), entry.via(), entry.eventType(),
                    entry.payloadText(), entry.prevHash(), entry.entryHash(),
                    JdbcTime.toInstant(rs, "created_at")))
            .stream().findFirst().orElseThrow();
        return persisted;
    }

    public List<AuditEntry> list(String sessionId) {
        return jdbc.query("""
                select * from audit_log where session_id = :sid order by session_seq
                """,
                new MapSqlParameterSource("sid", sessionId), ROW);
    }

    public void deleteSession(String sessionId) {
        jdbc.update("delete from audit_log where session_id = :sid",
            new MapSqlParameterSource("sid", sessionId));
    }
}
