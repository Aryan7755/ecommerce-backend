package com.aryan.ecommerce_backend.order.controller;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** User B must never see or use user A's data. */
class OwnershipIntegrationTest extends AbstractApiTest {

    private long newProduct(int stock) throws Exception {
        String admin = registerAdmin();
        return createProduct(admin, createCategory(admin), 100, stock);
    }

    @Test
    void userB_cannotReadUserAsOrder() throws Exception {
        String userA = registerUser();
        String userB = registerUser();
        long orderId = placeOrder(userA, newProduct(10));

        send(get("/api/orders/" + orderId), userB, null).andExpect(status().isForbidden());
        send(get("/api/orders/" + orderId), userA, null).andExpect(status().isOk());
    }

    @Test
    void userB_cannotCheckoutWithUserAsAddress_andStockIsUntouched() throws Exception {
        long productId = newProduct(10);
        String userA = registerUser();
        String userB = registerUser();
        long addressOfA = createAddress(userA);
        addToCart(userB, productId, 1);

        send(post("/api/orders/checkout"), userB, "{\"addressId\":%d}".formatted(addressOfA))
                .andExpect(status().isForbidden());

        assertThat(productStock(productId)).isEqualTo(10);
    }

    @Test
    void userB_cannotDeleteUserAsAddress() throws Exception {
        String userA = registerUser();
        String userB = registerUser();
        long addressOfA = createAddress(userA);

        send(delete("/api/addresses/" + addressOfA), userB, null)
                .andExpect(status().isForbidden());
    }

    @Test
    void orderList_containsOnlyOwnOrders() throws Exception {
        long productId = newProduct(10);
        String userA = registerUser();
        String userB = registerUser();
        placeOrder(userA, productId);
        placeOrder(userB, productId);

        send(get("/api/orders"), userA, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        assertThat(productStock(productId)).isEqualTo(8);
    }
}