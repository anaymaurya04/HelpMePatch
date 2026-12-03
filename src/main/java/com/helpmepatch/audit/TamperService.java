package com.helpmepatch.audit;

import com.helpmepatch.web.NotFoundException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TamperService {
    private final NamedParameterJdbcTemplate jdbc;

    public TamperService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public int tamper(String sessionId, int sessionSeq) {
        int updated = jdbc.update("""
                update audit_log
                set payload_text = payload_text || ' '
                where session_id = :sid and session_seq = :seq
                """,
                new MapSqlParameterSource("sid", sessionId).addValue("seq", sessionSeq));
        if (updated == 0) {
            throw new NotFoundException("audit entry not found");
        }
        return sessionSeq;
    }
}
