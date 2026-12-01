package com.helpmepatch.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class WarmupController {
    // Task 2.3 replaces this with a JdbcTemplate probe and schema initialization.
    @GetMapping("/warmup")
    public Map<String, String> warmup() {
        return Map.of("status", "warm");
    }
}
