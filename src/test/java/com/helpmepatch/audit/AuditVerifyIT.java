package com.helpmepatch.audit;

import com.helpmepatch.domain.EventType;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuditVerifyIT extends PostgresIT {
    @Autowired AuditService audit;
    @Autowired AuditVerifier verifier;
    @Autowired TamperService tamper;
    @Autowired JdbcTemplate jdbc;
    @Autowired NamedParameterJdbcTemplate namedJdbc;

    private String sid() {
        return "av-" + UUID.randomUUID();
    }

    private void appendThree(String sid) {
        var ctx = new AuditContext(sid, "demo-engineer", "engineer", "INTENT");
        audit.append(ctx, EventType.INTENT_RECEIVED, null, null, Map.of("n", 1));
        audit.append(ctx, EventType.PLAN_GENERATED, "r1", null, Map.of("n", 2));
        audit.append(ctx, EventType.POLICY_DECISION, "r1", null, Map.of("n", 3));
    }

    @Test
    void clean_chain_is_valid() {
        String sid = sid();
        appendThree(sid);
        assertThat(verifier.verify(sid)).isEqualTo(new AuditVerifyResult(true, null));
    }

    @Test
    void tampering_a_payload_breaks_that_sequence() {
        String sid = sid();
        appendThree(sid);

        tamper.tamper(sid, 2);

        var result = verifier.verify(sid);
        assertThat(result.valid()).isFalse();
        assertThat(result.brokenSeq()).isEqualTo(2);
    }

    @Test
    void tampering_the_prev_hash_breaks_that_sequence() {
        String sid = sid();
        appendThree(sid);
        namedJdbc.update("""
                update audit_log set prev_hash = repeat('0', 64)
                where session_id = :sid and session_seq = 2
                """, new MapSqlParameterSource("sid", sid));

        var result = verifier.verify(sid);
        assertThat(result.valid()).isFalse();
        assertThat(result.brokenSeq()).isEqualTo(2);
    }

    @Test
    void tampering_the_first_entry_reports_seq_one() {
        String sid = sid();
        appendThree(sid);
        tamper.tamper(sid, 1);

        var result = verifier.verify(sid);
        assertThat(result.valid()).isFalse();
        assertThat(result.brokenSeq()).isEqualTo(1);
    }

    @Test
    void tamper_of_a_missing_entry_is_a_not_found() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tamper.tamper(sid(), 99))
            .isInstanceOf(com.helpmepatch.web.NotFoundException.class);
    }
}
