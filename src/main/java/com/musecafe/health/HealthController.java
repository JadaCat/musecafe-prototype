package com.musecafe.health;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Minimal liveness endpoint for Phase 0 verification only.
 * <p>
 * This is a hand-written controller rather than Spring Boot Actuator, to keep the Phase 0
 * dependency set to exactly what was approved (Web, JDBC, H2, Test). It carries no
 * business meaning and is not part of any functional component (FC) or middleware (MW)
 * component defined in Deliverable 4 - it exists solely to prove the application starts
 * and serves HTTP requests.
 */
@RestController
public class HealthController {

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("application", "musecafe-prototype");
        body.put("phase", "Milestone 2 - backend API for the customer journey");
        body.put("timestamp", LocalDateTime.now().toString());
        return body;
    }
}
