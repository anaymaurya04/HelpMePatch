package com.helpmepatch.sim;

import com.helpmepatch.repo.FleetRepository;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class SeedServiceIT extends PostgresIT {
    @Autowired SeedService seed;
    @Autowired FleetRepository fleet;
    @Autowired JdbcTemplate jdbc;

    @Test
    void seeds_exact_demo_fleet() {
        seed.seedIfEmpty("s1");
        assertThat(fleet.findAll("s1")).hasSize(4);
        assertThat(fleet.find("s1", "payment-service", "prod").orElseThrow().currentVersion()).isEqualTo("v1.0.5");
        assertThat(fleet.find("s1", "payment-service", "prod").orElseThrow().errorRate())
            .isEqualByComparingTo("0.0600");
        assertThat(fleet.find("s1", "auth-service", "prod").orElseThrow().deployFrozen()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from deploys where session_id='s1'", Integer.class)).isEqualTo(8);
        assertThat(jdbc.queryForObject("select count(*) from app_logs where session_id='s1'", Integer.class)).isEqualTo(8);
    }

    @Test
    void seed_is_idempotent() {
        seed.seedIfEmpty("s2");
        seed.seedIfEmpty("s2");
        assertThat(fleet.findAll("s2")).hasSize(4);
        assertThat(jdbc.queryForObject("select count(*) from deploys where session_id='s2'", Integer.class)).isEqualTo(8);
    }

    @Test
    void sessions_are_isolated() {
        seed.seedIfEmpty("s3");
        seed.seedIfEmpty("s4");
        jdbc.update("update service_state set current_version='v1.0.4' where session_id='s3' and service_name='payment-service' and env='prod'");
        assertThat(fleet.find("s4", "payment-service", "prod").orElseThrow().currentVersion()).isEqualTo("v1.0.5");
    }

    @Test
    void cleanup_removes_sessions_idle_for_more_than_24_hours_before_seeding() {
        jdbc.update("""
            insert into service_state
              (session_id, service_name, env, current_version, replicas, deploy_frozen, error_rate, updated_at)
            values ('stale', 'payment-service', 'prod', 'v1.0.5', 4, false, 0.06, now() - interval '25 hours')
            """);
        seed.seedIfEmpty("fresh");
        assertThat(fleet.findAll("stale")).isEmpty();
        assertThat(fleet.findAll("fresh")).hasSize(4);
    }
}
