package com.aryan.ecommerce_backend.security.jwt;

import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceImplExtraTest {

    private static final String SECRET =
            "test-secret-key-for-unit-tests-must-be-long-enough-for-hs512-algorithm-signing";
    private static final String OTHER_SECRET =
            "another-secret-key-for-unit-tests-must-also-be-long-enough-for-hs512-signing-ok";

    private JwtServiceImpl jwtService;
    private UserDetails testUser;

    private static JwtProperties propertiesWith(String secret) {
        JwtProperties p = new JwtProperties();
        p.setSecret(secret);
        p.setAccessTokenExpiration(900000L);
        p.setRefreshTokenExpiration(604800000L);
        return p;
    }

    @BeforeEach
    void setUp() {
        jwtService = new JwtServiceImpl(propertiesWith(SECRET));
        testUser = new User("test@example.com", "password", List.of());
    }

    @Test
    void generateRefreshToken_isDifferentEveryTime() {
        // Two refreshes in the same second must not collide: the DB stores a hash of each token.
        String first = jwtService.generateRefreshToken(testUser);
        String second = jwtService.generateRefreshToken(testUser);

        assertNotEquals(first, second);
    }

    @Test
    void generateRefreshToken_carriesTheUsername() {
        String token = jwtService.generateRefreshToken(testUser);

        assertEquals("test@example.com", jwtService.extractUsername(token));
    }

    @Test
    void extractUsername_garbageWithWhitespace_throwsMalformedJwt() {
        // The same exception that caused the 500 you saw in the logs.
        assertThrows(MalformedJwtException.class,
                () -> jwtService.extractUsername("not a jwt"));
    }

    @Test
    void extractUsername_tokenSignedWithAnotherSecret_throwsSignatureException() {
        JwtServiceImpl other = new JwtServiceImpl(propertiesWith(OTHER_SECRET));
        String foreignToken = other.generateAccessToken(testUser);

        assertThrows(SignatureException.class,
                () -> jwtService.extractUsername(foreignToken));
    }
}