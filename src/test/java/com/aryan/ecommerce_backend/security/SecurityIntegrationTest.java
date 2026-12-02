package com.aryan.ecommerce_backend.security;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityIntegrationTest extends AbstractApiTest {

    // ---------- 401: not logged in ----------

    @ParameterizedTest(name = "{0} {1} without a token -> 401")
    @CsvSource({
            "GET,/api/cart",
            "GET,/api/orders",
            "GET,/api/addresses",
            "POST,/api/cart/items",
            "POST,/api/orders/checkout",
            "POST,/api/products",
            "POST,/api/categories",
            "PUT,/api/products/1",
            "DELETE,/api/products/1",
            "PUT,/api/orders/1/status"
    })
    void protectedEndpoint_withoutToken_returns401(String method, String path) throws Exception {
        send(request(HttpMethod.valueOf(method), path), null, "{}")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unauthorizedResponse_isJson() throws Exception {
        send(get("/api/cart"), null, null)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }

    // ---------- 403: logged in but not an admin ----------

    @ParameterizedTest(name = "normal USER calling {0} {1} -> 403")
    @CsvSource({
            "POST,/api/products",
            "PUT,/api/products/1",
            "DELETE,/api/products/1",
            "POST,/api/categories",
            "PUT,/api/orders/1/status"
    })
    void adminEndpoint_asNormalUser_returns403(String method, String path) throws Exception {
        String token = registerUser();

        send(request(HttpMethod.valueOf(method), path), token, "{}")
                .andExpect(status().isForbidden());
    }

    @Test
    void forbiddenResponse_isJson() throws Exception {
        String token = registerUser();

        send(request(HttpMethod.POST, "/api/categories"), token, "{}")
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }

    // ---------- admin can, public can read ----------

    @Test
    void admin_createsProduct_andAnonymousCanListIt() throws Exception {
        String admin = registerAdmin();
        long categoryId = createCategory(admin);
        long productId = createProduct(admin, categoryId, 500, 10);

        send(get("/api/products").param("categoryId", String.valueOf(categoryId)), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(productId));
    }

    @Test
    void publicEndpoints_needNoToken() throws Exception {
        send(get("/api/products"), null, null).andExpect(status().isOk());
        send(get("/api/categories"), null, null).andExpect(status().isOk());
        send(get("/v3/api-docs"), null, null).andExpect(status().isOk());
    }
}