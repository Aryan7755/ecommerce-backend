package com.aryan.ecommerce_backend.security.jwt;

import com.aryan.ecommerce_backend.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A bad token must never cause a 500. Protected endpoints answer 401,
 * public endpoints just ignore the token (so a client holding an expired
 * token can still log in or browse).
 */
class JwtFilterIntegrationTest extends AbstractApiTest {

    @Autowired private JwtService jwtService;
    @Autowired private JwtProperties jwtProperties;

    private static UserDetails userDetails(String email) {
        return new User(email, "x", List.of());
    }

    @Test
    void validToken_stillWorks() throws Exception {
        String token = registerUser();

        send(get("/api/cart"), token, null).andExpect(status().isOk());
    }

    @Test
    void garbageTokenWithWhitespace_returns401() throws Exception {
        // This exact input caused the 500 found in the audit.
        send(get("/api/cart"), "not a jwt", null).andExpect(status().isUnauthorized());
    }

    @Test
    void garbageTokenWithoutWhitespace_returns401() throws Exception {
        send(get("/api/cart"), "abc123", null).andExpect(status().isUnauthorized());
    }

    @Test
    void emptyBearerToken_returns401() throws Exception {
        send(get("/api/cart"), "", null).andExpect(status().isUnauthorized());
    }

    @Test
    void tamperedSignature_returns401() throws Exception {
        String valid = registerUser();
        String tampered = valid.substring(0, valid.length() - 5) + "XXXXX";

        send(get("/api/cart"), tampered, null).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredToken_returns401() throws Exception {
        String email = uniqueEmail("expired");
        registerUser(email);

        JwtProperties expiredProps = new JwtProperties();
        expiredProps.setSecret(jwtProperties.getSecret());   // same signing key as the app
        expiredProps.setAccessTokenExpiration(-1000L);       // already expired
        expiredProps.setRefreshTokenExpiration(604800000L);
        String expired = new JwtServiceImpl(expiredProps).generateAccessToken(userDetails(email));

        send(get("/api/cart"), expired, null).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenOfUnknownUser_returns401() throws Exception {
        // Correctly signed, but the user does not exist (for example, deleted).
        String token = jwtService.generateAccessToken(userDetails(uniqueEmail("ghost")));

        send(get("/api/cart"), token, null).andExpect(status().isUnauthorized());
    }

    @Test
    void badTokenOnPublicEndpoint_isIgnored() throws Exception {
        send(get("/api/products"), "not a jwt", null).andExpect(status().isOk());
    }
}