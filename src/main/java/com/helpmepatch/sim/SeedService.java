package com.helpmepatch.sim;

import com.helpmepatch.repo.SessionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class SeedService {
    private final JdbcTemplate jdbc;
    private final SessionRepository sessions;
    private final Clock clock;
    private final int cleanupHours;

    public SeedService(JdbcTemplate jdbc, SessionRepository sessions, Clock clock,
                       @Value("${helpmepatch.seed.cleanup-hours:24}") int cleanupHours) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.clock = clock;
        this.cleanupHours = cleanupHours;
    }

    @Transactional
    public void seedIfEmpty(String sessionId) {
        jdbc.query("select pg_advisory_xact_lock(hashtext(?)::bigint)",
            rs -> {
            }, sessionId);
        cleanupStaleSessions();
        Integer count = jdbc.queryForObject(
            "select count(*) from service_state where session_id = ?", Integer.class, sessionId);
        if (count != null && count > 0) {
            return;
        }
        Boolean hasSessionHistory = jdbc.queryForObject(
            "select exists (select 1 from audit_log where session_id = ?)",
            Boolean.class, sessionId);
        if (Boolean.TRUE.equals(hasSessionHistory)) {
            return;
        }
        insertServiceState(sessionId);
        insertDeploys(sessionId);
        insertLogs(sessionId);
    }

    public void cleanupStaleSessions() {
        List<String> stale = sessions.findStaleSessions(
            clock.instant().minus(cleanupHours, ChronoUnit.HOURS));
        for (String sessionId : stale) {
            sessions.deleteSession(sessionId);
        }
    }

    private void insertServiceState(String sessionId) {
        jdbc.update("""
            insert into service_state
              (session_id, service_name, env, current_version, replicas, deploy_frozen, error_rate, updated_at)
            values
              (?, 'payment-service', 'prod',    'v1.0.5', 4, false, 0.0600, now() - interval '20 minutes'),
              (?, 'payment-service', 'staging', 'v2.1.0', 1, false, 0.0030, now() - interval '1 hour'),
              (?, 'auth-service',    'prod',    'v2.3.1', 3, true,  0.0030, now() - interval '2 days'),
              (?, 'order-service',   'prod',    'v3.0.2', 3, false, 0.0030, now() - interval '1 day')
            """, sessionId, sessionId, sessionId, sessionId);
    }

    private void insertDeploys(String sessionId) {
        jdbc.update("""
            insert into deploys (session_id, service_name, env, version, kind, healthy, changelog, deployed_at)
            select ?, r.service_name, v.env, r.version, 'DEPLOY', r.healthy, r.changelog, now() - v.age
            from (values
              ('payment-service', 'prod',    'v1.0.3', interval '3 days'),
              ('payment-service', 'prod',    'v1.0.4', interval '2 days'),
              ('payment-service', 'prod',    'v1.0.5', interval '20 minutes'),
              ('payment-service', 'staging', 'v2.1.0', interval '1 hour'),
              ('auth-service',    'prod',    'v2.3.0', interval '9 days'),
              ('auth-service',    'prod',    'v2.3.1', interval '2 days'),
              ('order-service',   'prod',    'v3.0.1', interval '6 days'),
              ('order-service',   'prod',    'v3.0.2', interval '1 day')
            ) as v(service_name, env, version, age)
            join releases r on r.service_name = v.service_name and r.version = v.version
            """, sessionId);
    }

    private void insertLogs(String sessionId) {
        jdbc.update("""
            insert into app_logs (session_id, service_name, level, message, logged_at) values
              (?, 'payment-service', 'INFO',  'deploy v1.0.5 complete; 4/4 replicas ready', now() - interval '20 minutes'),
              (?, 'payment-service', 'ERROR', 'gateway timeout after 3000ms (attempt 1/5) order=88121', now() - interval '19 minutes'),
              (?, 'payment-service', 'WARN',  'retry storm: 5 attempts per request, queue depth 412', now() - interval '19 minutes'),
              (?, 'payment-service', 'ERROR', 'payment client: connection pool exhausted', now() - interval '18 minutes'),
              (?, 'payment-service', 'ERROR', 'POST /v1/charge returned 502; error rate 6.0%', now() - interval '17 minutes'),
              (?, 'payment-service', 'ERROR', 'gateway timeout after 3000ms (attempt 1/5) order=88340', now() - interval '10 minutes'),
              (?, 'auth-service',    'INFO',  'deploy freeze enabled by release management', now() - interval '3 hours'),
              (?, 'order-service',   'INFO',  'healthy; 3/3 replicas ready', now() - interval '1 hour')
            """, sessionId, sessionId, sessionId, sessionId, sessionId, sessionId, sessionId, sessionId);
    }
}
