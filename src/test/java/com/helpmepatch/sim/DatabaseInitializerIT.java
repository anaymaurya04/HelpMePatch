package com.helpmepatch.sim;

import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseInitializerIT extends PostgresIT {
    @Autowired DatabaseInitializer initializer;
    @Autowired JdbcTemplate jdbc;

    @Test
    void creates_all_tables_and_seeds_releases() {
        assertThat(initializer.ensureSchema()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from releases", Integer.class)).isEqualTo(11);
        assertThat(jdbc.queryForObject(
            "select count(*) from information_schema.tables where table_schema='public'", Integer.class))
            .isEqualTo(11);
    }

    @Test
    void is_idempotent() {
        assertThat(initializer.ensureSchema()).isTrue();
        assertThat(initializer.ensureSchema()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from releases", Integer.class)).isEqualTo(11);
    }
}
