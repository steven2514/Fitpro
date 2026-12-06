package com.proyecto.fitpro.tenant;

import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HealthController {
    private final JdbcTemplate jdbc;
    HealthController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/api/v1/health/live")
    ResponseEntity<Void> live() { return ResponseEntity.noContent().build(); }

    @GetMapping("/api/v1/health/ready")
    ResponseEntity<Void> ready() {
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return ResponseEntity.noContent().build();
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(503).build();
        }
    }
}
