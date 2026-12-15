package com.aryan.ecommerce_backend.config;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class RequestIdIntegrationTest extends AbstractApiTest {

    private String requestIdFor(String clientId) throws Exception {
        var request = get("/api/products");
        if (clientId != null) {
            request.header("X-Request-Id", clientId);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        return result.getResponse().getHeader("X-Request-Id");
    }

    @Test
    void everyResponse_hasARequestId() throws Exception {
        assertThat(requestIdFor(null)).isNotBlank();
    }

    @Test
    void generatedIds_areDifferentPerRequest() throws Exception {
        assertThat(requestIdFor(null)).isNotEqualTo(requestIdFor(null));
    }

    @Test
    void safeClientSuppliedId_isKept() throws Exception {
        assertThat(requestIdFor("trace-abc_123.xyz")).isEqualTo("trace-abc_123.xyz");
    }

    @Test
    void unsafeClientSuppliedId_isReplaced() throws Exception {
        String result = requestIdFor("bad id with spaces & symbols");

        assertThat(result).isNotEqualTo("bad id with spaces & symbols");
        assertThat(result).matches("[0-9a-f-]{36}");
    }

    @Test
    void tooLongClientSuppliedId_isReplaced() throws Exception {
        String longId = "a".repeat(65);

        assertThat(requestIdFor(longId)).isNotEqualTo(longId);
    }
}