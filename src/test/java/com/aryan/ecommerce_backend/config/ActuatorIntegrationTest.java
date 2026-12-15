package com.aryan.ecommerce_backend.config;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ActuatorIntegrationTest extends AbstractApiTest {

    @Test
    void health_isPublic_andReportsUp() throws Exception {
        send(get("/actuator/health"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void health_doesNotLeakDetails() throws Exception {
        send(get("/actuator/health"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void otherActuatorEndpoints_areNotExposed() throws Exception {
        send(get("/actuator/env"), null, null).andExpect(status().isUnauthorized());
        send(get("/actuator/beans"), null, null).andExpect(status().isUnauthorized());
    }
}