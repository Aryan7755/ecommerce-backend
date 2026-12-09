package com.aryan.ecommerce_backend.order.controller;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class IdempotentCheckoutIntegrationTest extends AbstractApiTest {

    private record Result(int status, String body) {}

    private long newProduct(int stock) throws Exception {
        String admin = registerAdmin();
        return createProduct(admin, createCategory(admin), 100, stock);
    }

    private Result checkout(String token, long addressId, String key) throws Exception {
        var request = post("/api/orders/checkout");
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        MvcResult result = send(request, token, "{\"addressId\":%d}".formatted(addressId)).andReturn();
        return new Result(result.getResponse().getStatus(), result.getResponse().getContentAsString());
    }

    private long orderId(Result result) throws Exception {
        return objectMapper.readTree(result.body()).get("id").asLong();
    }

    private int orderCount(String token) throws Exception {
        MvcResult result = send(get("/api/orders"), token, null).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).size();
    }

    @Test
    void sameKeyTwice_returnsTheSameOrder_createsOneOrder_decrementsStockOnce() throws Exception {
        long productId = newProduct(10);
        String token = registerUser();
        long addressId = createAddress(token);
        addToCart(token, productId, 1);

        Result first = checkout(token, addressId, "key-1");
        Result retry = checkout(token, addressId, "key-1");   // the cart is empty by now

        assertThat(first.status()).isEqualTo(200);
        assertThat(retry.status()).isEqualTo(200);
        assertThat(orderId(retry)).isEqualTo(orderId(first));
        assertThat(orderCount(token)).isEqualTo(1);
        assertThat(productStock(productId)).isEqualTo(9);
    }

    @Test
    void noKey_twoCheckouts_createTwoOrders() throws Exception {
        // Clients that don't send the header keep the old behaviour.
        long productId = newProduct(10);
        String token = registerUser();
        long addressId = createAddress(token);

        addToCart(token, productId, 1);
        Result first = checkout(token, addressId, null);
        addToCart(token, productId, 1);
        Result second = checkout(token, addressId, null);

        assertThat(orderId(second)).isNotEqualTo(orderId(first));
        assertThat(orderCount(token)).isEqualTo(2);
        assertThat(productStock(productId)).isEqualTo(8);
    }

    @Test
    void differentKeys_createSeparateOrders() throws Exception {
        long productId = newProduct(10);
        String token = registerUser();
        long addressId = createAddress(token);

        addToCart(token, productId, 1);
        Result first = checkout(token, addressId, "key-a");
        addToCart(token, productId, 1);
        Result second = checkout(token, addressId, "key-b");

        assertThat(orderId(second)).isNotEqualTo(orderId(first));
        assertThat(orderCount(token)).isEqualTo(2);
        assertThat(productStock(productId)).isEqualTo(8);
    }

    @Test
    void sameKeyUsedByTwoDifferentUsers_doesNotCollide() throws Exception {
        long productId = newProduct(10);
        String userA = registerUser();
        String userB = registerUser();
        long addressA = createAddress(userA);
        long addressB = createAddress(userB);
        addToCart(userA, productId, 1);
        addToCart(userB, productId, 1);

        Result a = checkout(userA, addressA, "shared-key");
        Result b = checkout(userB, addressB, "shared-key");

        assertThat(a.status()).isEqualTo(200);
        assertThat(b.status()).isEqualTo(200);
        assertThat(orderId(a)).isNotEqualTo(orderId(b));
        assertThat(productStock(productId)).isEqualTo(8);
    }

    @Test
    void keyLongerThan64Characters_returns400_andChangesNothing() throws Exception {
        long productId = newProduct(10);
        String token = registerUser();
        long addressId = createAddress(token);
        addToCart(token, productId, 1);

        Result result = checkout(token, addressId, "x".repeat(65));

        assertThat(result.status()).isEqualTo(400);
        assertThat(orderCount(token)).isZero();
        assertThat(productStock(productId)).isEqualTo(10);
    }

    @Test
    void sameKeySentEightTimesAtOnce_createsExactlyOneOrder() throws Exception {
        long productId = newProduct(10);
        String token = registerUser();
        long addressId = createAddress(token);
        addToCart(token, productId, 1);

        int requests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch go = new CountDownLatch(1);
        List<Result> results = new ArrayList<>();
        try {
            List<Future<Result>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return checkout(token, addressId, "same-key");
                }));
            }
            ready.await();
            go.countDown();
            for (Future<Result> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).as("results=%s", results).allMatch(r -> r.status() == 200);

        Set<Long> orderIds = new HashSet<>();
        for (Result result : results) {
            orderIds.add(orderId(result));
        }
        assertThat(orderIds).as("distinct order ids").hasSize(1);
        assertThat(orderCount(token)).isEqualTo(1);
        assertThat(productStock(productId)).isEqualTo(9);   // decremented once, not 8 times
    }
}