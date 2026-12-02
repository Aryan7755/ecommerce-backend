package com.aryan.ecommerce_backend;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Helpers for API-level tests. All data uses unique names/emails because the
 * MySQL container is shared by every integration test class.
 */
public abstract class AbstractApiTest extends AbstractIntegrationTest {

    @Autowired protected MockMvc mockMvc;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected JdbcTemplate jdbcTemplate;

    protected static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@test.com";
    }

    /** Sends a request as JSON. token and body may be null. */
    protected ResultActions send(MockHttpServletRequestBuilder request, String token, String body)
            throws Exception {
        request.contentType(MediaType.APPLICATION_JSON);
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.content(body);
        return mockMvc.perform(request);
    }

    protected long idOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    // ---------- users ----------

    /** Registers a normal USER and returns the access token. */
    protected String registerUser(String email) throws Exception {
        MvcResult result = send(post("/api/auth/register"), null,
                """
                {"name":"Test","email":"%s","password":"password123"}
                """.formatted(email))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("accessToken").asText();
    }

    protected String registerUser() throws Exception {
        return registerUser(uniqueEmail("user"));
    }

    /** Same as the README: an admin is a user whose role column was changed in the database.
     *  The token has no role claim, so the existing token gets admin rights immediately. */
    protected String registerAdmin() throws Exception {
        String email = uniqueEmail("admin");
        String token = registerUser(email);
        jdbcTemplate.update("UPDATE users SET role = 'ADMIN' WHERE email = ?", email);
        return token;
    }

    // ---------- catalog ----------

    protected long createCategory(String adminToken) throws Exception {
        MvcResult result = send(post("/api/categories"), adminToken,
                """
                {"name":"Cat-%s"}
                """.formatted(UUID.randomUUID()))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        return idOf(result);
    }

    protected long createProduct(String adminToken, long categoryId, int price, int stock)
            throws Exception {
        MvcResult result = send(post("/api/products"), adminToken,
                """
                {"name":"P-%s","description":"test product","price":%d,"stockQuantity":%d,"categoryId":%d}
                """.formatted(UUID.randomUUID(), price, stock, categoryId))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        return idOf(result);
    }

    protected int productStock(long productId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/products/" + productId)).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("stockQuantity").asInt();
    }

    // ---------- shopping ----------

    protected long createAddress(String token) throws Exception {
        MvcResult result = send(post("/api/addresses"), token,
                """
                {"street":"1 Test St","city":"TestCity","state":"TS","zip":"00000","isDefault":true}
                """)
                .andExpect(status().isOk())
                .andReturn();
        return idOf(result);
    }

    protected void addToCart(String token, long productId, int quantity) throws Exception {
        send(post("/api/cart/items"), token,
                """
                {"productId":%d,"quantity":%d}
                """.formatted(productId, quantity))
                .andExpect(status().isOk());
    }

    /** Address + one item in the cart + checkout. Returns the order id. */
    protected long placeOrder(String token, long productId) throws Exception {
        long addressId = createAddress(token);
        addToCart(token, productId, 1);
        MvcResult result = send(post("/api/orders/checkout"), token,
                "{\"addressId\":%d}".formatted(addressId))
                .andExpect(status().isOk())
                .andReturn();
        return idOf(result);
    }
}