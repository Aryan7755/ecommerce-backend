package com.aryan.ecommerce_backend.token.service;

import com.aryan.ecommerce_backend.exception.BadRequestException;
import com.aryan.ecommerce_backend.security.jwt.JwtProperties;
import com.aryan.ecommerce_backend.token.entity.RefreshToken;
import com.aryan.ecommerce_backend.token.repository.RefreshTokenRepository;
import com.aryan.ecommerce_backend.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

// Same package as RefreshTokenService on purpose: hash() is package-private.
@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    private static final String RAW = "raw-refresh-token-value";

    @Mock private RefreshTokenRepository repository;
    @Mock private JwtProperties jwtProperties;

    @InjectMocks private RefreshTokenService service;

    private User user;

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).name("Test User").email("user@test.com").build();
    }

    private RefreshToken storedToken(LocalDateTime expiresAt) {
        return RefreshToken.builder()
                .user(user)
                .tokenHash(RefreshTokenService.hash(RAW))
                .expiresAt(expiresAt)
                .build();
    }

    private void givenRepositoryHolds(RefreshToken token) {
        when(repository.findByTokenHash(RefreshTokenService.hash(RAW)))
                .thenReturn(Optional.of(token));
    }

    // ---------- hash ----------

    @Test
    void hash_isSha256Hex() {
        // Well-known SHA-256 test vector for "abc"
        assertThat(RefreshTokenService.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    // ---------- store ----------

    @Test
    void store_savesOnlyTheHashNeverTheRawToken() {
        when(jwtProperties.getRefreshTokenExpiration()).thenReturn(604_800_000L); // 7 days in ms

        service.store(user, RAW);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(captor.capture());
        RefreshToken saved = captor.getValue();

        assertThat(saved.getTokenHash())
                .isEqualTo(RefreshTokenService.hash(RAW))
                .isNotEqualTo(RAW)
                .hasSize(64);
        assertThat(saved.getUser()).isSameAs(user);
        assertThat(saved.isRevoked()).isFalse();
        assertThat(saved.getExpiresAt())
                .isAfter(LocalDateTime.now().plusDays(6))
                .isBefore(LocalDateTime.now().plusDays(8));
    }

    // ---------- consume ----------

    @Test
    void consume_validToken_revokesItAndReturnsOwner() {
        RefreshToken token = storedToken(LocalDateTime.now().plusHours(1));
        givenRepositoryHolds(token);

        User result = service.consume(RAW);

        assertThat(result).isSameAs(user);
        assertThat(token.isRevoked()).isTrue();
    }

    @Test
    void consume_unknownToken_throwsBadRequest() {
        when(repository.findByTokenHash(RefreshTokenService.hash(RAW))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.consume(RAW))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Invalid refresh token");
    }

    @Test
    void consume_alreadyRevokedToken_throwsBadRequest() {
        RefreshToken token = storedToken(LocalDateTime.now().plusHours(1));
        token.setRevoked(true);
        givenRepositoryHolds(token);

        assertThatThrownBy(() -> service.consume(RAW))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Invalid refresh token");
    }

    @Test
    void consume_expiredToken_throwsBadRequestAndStaysUnrevoked() {
        RefreshToken token = storedToken(LocalDateTime.now().minusMinutes(1));
        givenRepositoryHolds(token);

        assertThatThrownBy(() -> service.consume(RAW))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Invalid refresh token");

        assertThat(token.isRevoked()).isFalse();
    }

    @Test
    void consume_sameTokenTwice_secondAttemptIsRejected() {
        // This is rotation: a token works exactly once.
        RefreshToken token = storedToken(LocalDateTime.now().plusHours(1));
        givenRepositoryHolds(token);

        service.consume(RAW);

        assertThatThrownBy(() -> service.consume(RAW))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Invalid refresh token");
    }

    // ---------- revoke ----------

    @Test
    void revoke_existingToken_marksItRevoked() {
        RefreshToken token = storedToken(LocalDateTime.now().plusHours(1));
        givenRepositoryHolds(token);

        service.revoke(RAW);

        assertThat(token.isRevoked()).isTrue();
    }

    @Test
    void revoke_unknownToken_doesNothingAndDoesNotThrow() {
        when(repository.findByTokenHash(RefreshTokenService.hash(RAW))).thenReturn(Optional.empty());

        service.revoke(RAW);

        verify(repository, never()).save(any());
    }
}