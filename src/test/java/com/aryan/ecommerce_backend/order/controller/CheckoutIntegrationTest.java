package com.aryan.ecommerce_backend.order.controller;

import com.aryan.ecommerce_backend.AbstractIntegrationTest;
import com.aryan.ecommerce_backend.product.entity.Category;
import com.aryan.ecommerce_backend.product.entity.Product;
import com.aryan.ecommerce_backend.product.repository.CategoryRepository;
import com.aryan.ecommerce_backend.product.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CheckoutIntegrationTest extends AbstractIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;

    @Test
    void fullCheckoutFlow_registerToOrder() throws Exception {
        // 1. Register
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Buyer\",\"email\":\"buyer@test.com\",\"password\":\"password123\"}"));

        // 2. Login
        var loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"buyer@test.com\",\"password\":\"password123\"}"))
                .andReturn();
        String token = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .get("accessToken").asText();

        // Test data: a category and a product with 100 in stock
        Category category = categoryRepository.save(
                Category.builder().name("Test Category").build());

        Product product = productRepository.save(
                Product.builder()
                        .name("Test Product")
                        .price(new BigDecimal("10.00"))
                        .stockQuantity(100)
                        .category(category)
                        .build());

        // 3. Add address
        var addressResult = mockMvc.perform(post("/api/addresses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"street\":\"1 Test St\",\"city\":\"TestCity\",\"state\":\"TS\",\"zip\":\"00000\",\"isDefault\":true}"))
                .andExpect(status().isOk())
                .andReturn();
        long addressId = objectMapper.readTree(addressResult.getResponse().getContentAsString())
                .get("id").asLong();

        // 4. Add to cart (uses the real id of the product we just saved)
        mockMvc.perform(post("/api/cart/items")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"productId\":%d,\"quantity\":1}", product.getId())))
                .andExpect(status().isOk());

        // 5. Checkout
        mockMvc.perform(post("/api/orders/checkout")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"addressId\":%d}", addressId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));

        // 6. Checkout must have decremented the stock in the database
        int stockAfter = productRepository.findById(product.getId())
                .orElseThrow()
                .getStockQuantity();
        assertEquals(99, stockAfter);
    }
}