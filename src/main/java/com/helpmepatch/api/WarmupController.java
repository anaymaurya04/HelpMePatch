package com.helpmepatch.api;

import com.helpmepatch.sim.DatabaseInitializer;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class WarmupController {
    private final DatabaseInitializer initializer;
    private final JdbcTemplate jdbc;

    public WarmupController(DatabaseInitializer initializer, JdbcTemplate jdbc) {
        this.initializer = initializer;
        this.jdbc = jdbc;
    }

    @GetMapping("/warmup")
    public ResponseEntity<Map<String, Object>> warmup() {
        boolean ready = initializer.ensureSchema();
        try {
            Integer one = jdbc.queryForObject("select 1", Integer.class);
            boolean warm = ready && one != null;
            return ResponseEntity.ok(Map.of("status", warm ? "warm" : "degraded"));
        } catch (DataAccessException e) {
            return ResponseEntity.status(503).body(Map.of("status", "degraded"));
        }
    }
}
