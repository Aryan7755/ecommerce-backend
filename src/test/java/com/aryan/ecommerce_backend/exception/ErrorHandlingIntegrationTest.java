package com.aryan.ecommerce_backend.exception;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every error must come back as JSON with the right status, never a 500. */
class ErrorHandlingIntegrationTest extends AbstractApiTest {

    // ---------- 401 ----------

    @Test
    void login_wrongPassword_returns401() throws Exception {
        String email = uniqueEmail("wrongpw");
        registerUser(email);

        send(post("/api/auth/login"), null,
                """
                {"email":"%s","password":"wrong-password"}
                """.formatted(email))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void login_unknownEmail_returns401() throws Exception {
        send(post("/api/auth/login"), null,
                """
                {"email":"%s","password":"password123"}
                """.formatted(uniqueEmail("nobody")))
                .andExpect(status().isUnauthorized());
    }

    // ---------- 400 ----------

    @Test
    void register_emptyBody_returns400WithFieldErrors() throws Exception {
        send(post("/api/auth/register"), null, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors").isMap());
    }

    @Test
    void malformedJson_returns400() throws Exception {
        send(post("/api/auth/register"), null, "{not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed or invalid request body"));
    }

    @Test
    void nonNumericId_returns400() throws Exception {
        send(get("/api/products/abc"), null, null)
                .andExpect(status().isBadRequest());
    }

    @Test
    void cart_negativeQuantity_returns400WithFieldError() throws Exception {
        String token = registerUser();

        send(post("/api/cart/items"), token, "{\"productId\":1,\"quantity\":-1}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.quantity").exists());
    }

    @Test
    void cart_quantityAboveStock_returns400() throws Exception {
        String admin = registerAdmin();
        long productId = createProduct(admin, createCategory(admin), 100, 2);
        String token = registerUser();

        send(post("/api/cart/items"), token,
                "{\"productId\":%d,\"quantity\":5}".formatted(productId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Insufficient stock"));
    }

    @Test
    void checkout_emptyCart_returns400() throws Exception {
        String token = registerUser();
        long addressId = createAddress(token);

        send(post("/api/orders/checkout"), token, "{\"addressId\":%d}".formatted(addressId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Cart is empty"));
    }

    // ---------- 404 / 405 ----------

    @Test
    void unknownProduct_returns404WithMessage() throws Exception {
        send(get("/api/products/999999"), null, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product not found"));
    }

    @Test
    void unknownRoute_returns404() throws Exception {
        String token = registerUser();

        send(get("/api/does-not-exist"), token, null)
                .andExpect(status().isNotFound());
    }

    @Test
    void unsupportedMethod_returns405() throws Exception {
        String token = registerUser();

        send(patch("/api/products/1"), token, "{}")
                .andExpect(status().isMethodNotAllowed());
    }
}