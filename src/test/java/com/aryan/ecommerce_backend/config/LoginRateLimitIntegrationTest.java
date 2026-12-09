package com.aryan.ecommerce_backend.config;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Overrides the high limit from AbstractIntegrationTest: this class gets its own context
// with a limit of 3 attempts per minute.
@TestPropertySource(properties = "app.rate-limit.login-per-minute=3")
class LoginRateLimitIntegrationTest extends AbstractApiTest {

    @Test
    void fourthLoginAttemptWithinAMinute_returns429() throws Exception {
        String body = """
                {"email":"%s","password":"wrong-password"}
                """.formatted(uniqueEmail("ratelimit"));

        for (int attempt = 1; attempt <= 3; attempt++) {
            send(post("/api/auth/login"), null, body)
                    .andExpect(status().isUnauthorized());
        }

        send(post("/api/auth/login"), null, body)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429));
    }

    @Test
    void otherEndpoints_areNotRateLimited() throws Exception {
        for (int i = 0; i < 6; i++) {
            registerUser();   // register is never limited
        }
    }
}