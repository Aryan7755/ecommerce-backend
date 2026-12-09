package com.aryan.ecommerce_backend.auth.controller;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RegisterValidationIntegrationTest extends AbstractApiTest {

    @Test
    void missingPassword_returns400WithFieldError() throws Exception {
        send(post("/api/auth/register"), null,
                "{\"name\":\"Test\",\"email\":\"%s\"}".formatted(uniqueEmail("nopw")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void passwordLongerThan72_returns400() throws Exception {
        send(post("/api/auth/register"), null,
                "{\"name\":\"Test\",\"email\":\"%s\",\"password\":\"%s\"}"
                        .formatted(uniqueEmail("longpw"), "a".repeat(73)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void blankName_returns400() throws Exception {
        send(post("/api/auth/register"), null,
                "{\"name\":\"  \",\"email\":\"%s\",\"password\":\"password123\"}"
                        .formatted(uniqueEmail("noname")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists());
    }

    @ParameterizedTest(name = "email \"{0}\" is rejected")
    @CsvSource({"not-an-email", "missing-at.example.com", "@no-local-part.com"})
    void invalidEmail_returns400(String email) throws Exception {
        send(post("/api/auth/register"), null,
                "{\"name\":\"Test\",\"email\":\"%s\",\"password\":\"password123\"}".formatted(email))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists());
    }

    @Test
    void shortPassword_returns400() throws Exception {
        send(post("/api/auth/register"), null,
                "{\"name\":\"Test\",\"email\":\"%s\",\"password\":\"short\"}"
                        .formatted(uniqueEmail("shortpw")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").exists());
    }
}