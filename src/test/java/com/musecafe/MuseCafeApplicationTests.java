package com.musecafe;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Minimal Phase 0 smoke test: confirms the Spring application context loads successfully,
 * i.e. that every existing com.musecafe class on the classpath is at least compatible with
 * being present in a Spring Boot application (none of them are Spring beans yet in Phase 0,
 * so this only proves there is no classpath or startup failure).
 */
@SpringBootTest
class MuseCafeApplicationTests {

    @Test
    void contextLoads() {
        // Intentionally empty: a failure to load the context fails this test.
    }
}
