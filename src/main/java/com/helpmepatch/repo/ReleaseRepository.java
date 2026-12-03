package com.helpmepatch.repo;

import com.helpmepatch.domain.Release;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;

@Repository
public class ReleaseRepository {
    private static final RowMapper<Release> ROW = (rs, i) -> new Release(
        rs.getString("service_name"),
        rs.getString("version"),
        rs.getBoolean("healthy"),
        rs.getString("changelog"));

    private final NamedParameterJdbcTemplate jdbc;

    public ReleaseRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Release> find(String service, String version) {
        return jdbc.query("""
                select service_name, version, healthy, changelog
                from releases where service_name = :service and version = :version
                """,
                new MapSqlParameterSource("service", service).addValue("version", version),
                ROW).stream().findFirst();
    }

    public boolean exists(String service, String version) {
        Integer count = jdbc.queryForObject(
            "select count(*) from releases where service_name = :service and version = :version",
            new MapSqlParameterSource("service", service).addValue("version", version),
            Integer.class);
        return count != null && count > 0;
    }

    public java.util.List<Release> findByService(String service) {
        return jdbc.query("""
                select service_name, version, healthy, changelog
                from releases where service_name = :service order by version
                """,
                new MapSqlParameterSource("service", service), ROW);
    }

    public List<Release> findAll() {
        return jdbc.query("""
                select service_name, version, healthy, changelog
                from releases order by service_name, version
                """, ROW);
    }
}
