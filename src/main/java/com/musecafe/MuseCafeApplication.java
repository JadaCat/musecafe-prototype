package com.musecafe;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the Muse Cafe Deliverable 5 prototype (Phase 0 scaffold).
 * <p>
 * This class intentionally contains no business logic. It only bootstraps the Spring
 * application context so that the existing com.musecafe domain, service and middleware
 * classes (carried over unchanged from the J3 archive) can later be wired in as Spring
 * beans, phase by phase, starting with persistence (Phase 1).
 */
@SpringBootApplication
public class MuseCafeApplication {

    public static void main(String[] args) {
        SpringApplication.run(MuseCafeApplication.class, args);
    }
}
