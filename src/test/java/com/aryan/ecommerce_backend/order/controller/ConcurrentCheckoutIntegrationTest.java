package com.aryan.ecommerce_backend.order.controller;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Many buyers check out at the same moment. Stock must never be oversold.
 * Losers must get a clean 400 (insufficient stock) or 409 (conflict), never a 500.
 */
class ConcurrentCheckoutIntegrationTest extends AbstractApiTest {

    private record Buyer(String token, long addressId) {}

    private long productWithStock(int stock) throws Exception {
        String admin = registerAdmin();
        return createProduct(admin, createCategory(admin), 100, stock);
    }

    /** Creates `count` users who each already have 1 unit of the product in their cart. */
    private List<Buyer> buyersWithItemInCart(long productId, int count) throws Exception {
        List<Buyer> buyers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String token = registerUser();
            long addressId = createAddress(token);
            addToCart(token, productId, 1);
            buyers.add(new Buyer(token, addressId));
        }
        return buyers;
    }

    /** Releases every checkout at the same instant and returns the HTTP status of each. */
    private List<Integer> checkoutAllAtOnce(List<Buyer> buyers) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(buyers.size());
        CountDownLatch ready = new CountDownLatch(buyers.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Buyer buyer : buyers) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return send(post("/api/orders/checkout"), buyer.token(),
                            "{\"addressId\":%d}".formatted(buyer.addressId()))
                            .andReturn().getResponse().getStatus();
                }));
            }
            ready.await();
            go.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(60, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void lastItem_eightBuyersAtOnce_exactlyOneWins() throws Exception {
        long productId = productWithStock(1);
        List<Buyer> buyers = buyersWithItemInCart(productId, 8);

        List<Integer> statuses = checkoutAllAtOnce(buyers);

        long winners = statuses.stream().filter(s -> s == 200).count();
        assertThat(winners).as("successful checkouts, statuses=%s", statuses).isEqualTo(1);
        assertThat(statuses).filteredOn(s -> s != 200).allMatch(s -> s == 400 || s == 409);
        assertThat(productStock(productId)).isZero();
    }

    @Test
    void stockOfFive_eightBuyersAtOnce_exactlyFiveWin_andStockEndsAtZero() throws Exception {
        long productId = productWithStock(5);
        List<Buyer> buyers = buyersWithItemInCart(productId, 8);

        List<Integer> statuses = checkoutAllAtOnce(buyers);

        long winners = statuses.stream().filter(s -> s == 200).count();
        assertThat(winners).as("successful checkouts, statuses=%s", statuses).isEqualTo(5);
        assertThat(statuses).filteredOn(s -> s != 200).allMatch(s -> s == 400 || s == 409);
        assertThat(productStock(productId)).isZero();
    }
}