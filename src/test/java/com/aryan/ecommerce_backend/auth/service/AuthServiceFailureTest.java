package com.aryan.ecommerce_backend.auth.service;

import com.aryan.ecommerce_backend.auth.dto.AuthResponse;
import com.aryan.ecommerce_backend.auth.dto.LoginRequest;
import com.aryan.ecommerce_backend.auth.dto.RegisterRequest;
import com.aryan.ecommerce_backend.exception.BadRequestException;
import com.aryan.ecommerce_backend.exception.ResourceNotFoundException;
import com.aryan.ecommerce_backend.security.jwt.JwtService;
import com.aryan.ecommerce_backend.token.service.RefreshTokenService;
import com.aryan.ecommerce_backend.user.entity.Role;
import com.aryan.ecommerce_backend.user.entity.User;
import com.aryan.ecommerce_backend.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceFailureTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtService jwtService;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private RefreshTokenService refreshTokenService;

    @InjectMocks private AuthService authService;

    // ---------- helpers ----------

    private void givenTokenGeneration() {
        when(jwtService.generateAccessToken(any())).thenReturn("access-token");
        when(jwtService.generateRefreshToken(any())).thenReturn("refresh-token");
    }

    private User existingUser() {
        return User.builder().id(1L)
                .name("Existing").email("existing@test.com")
                .password("ENCODED").role(Role.USER).provider("LOCAL").build();
    }

    // =====================================================
    // register
    // =====================================================

    @Test
    void register_duplicateEmail_throwsAndSavesNothing() {
        when(userRepository.existsByEmail("dup@test.com")).thenReturn(true);

        assertThatThrownBy(() ->
                authService.register(new RegisterRequest("Dup", "dup@test.com", "password123")))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("User is already registered.");

        verify(userRepository, never()).save(any());
        verifyNoInteractions(passwordEncoder, jwtService, refreshTokenService);
    }

    @Test
    void register_newUser_hashesPasswordAssignsUserRoleAndIssuesTokens() {
        when(userRepository.existsByEmail("new@test.com")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("ENCODED");
        givenTokenGeneration();

        AuthResponse response =
                authService.register(new RegisterRequest("New User", "new@test.com", "password123"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();

        assertThat(saved.getPassword()).isEqualTo("ENCODED").isNotEqualTo("password123");
        assertThat(saved.getRole()).isEqualTo(Role.USER);   // nobody self-registers as ADMIN
        assertThat(saved.getProvider()).isEqualTo("LOCAL");

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isEqualTo("refresh-token");
        verify(refreshTokenService).store(any(User.class), eq("refresh-token"));
    }

    // =====================================================
    // login
    // =====================================================

    @Test
    void login_wrongPassword_throwsAndIssuesNoTokens() {
        when(authenticationManager.authenticate(any()))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        assertThatThrownBy(() ->
                authService.login(new LoginRequest("user@test.com", "wrong")))
                .isInstanceOf(BadCredentialsException.class);

        verify(userRepository, never()).findByEmail(anyString());
        verifyNoInteractions(jwtService, refreshTokenService);
    }

    @Test
    void login_authenticatedButUserRowMissing_throwsNotFound() {
        // authenticate() is not stubbed: a mock returns null, which login() ignores.
        when(userRepository.findByEmail("ghost@test.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                authService.login(new LoginRequest("ghost@test.com", "password123")))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found");

        verifyNoInteractions(jwtService, refreshTokenService);
    }

    @Test
    void login_validCredentials_storesTheNewRefreshToken() {
        User user = existingUser();
        when(userRepository.findByEmail("existing@test.com")).thenReturn(Optional.of(user));
        givenTokenGeneration();

        authService.login(new LoginRequest("existing@test.com", "password123"));

        verify(refreshTokenService).store(user, "refresh-token");
    }

    // =====================================================
    // refresh (rotation)
    // =====================================================

    @Test
    void refresh_invalidToken_propagatesErrorAndIssuesNothing() {
        when(refreshTokenService.consume("bad-token"))
                .thenThrow(new BadRequestException("Invalid refresh token"));

        assertThatThrownBy(() -> authService.refresh("bad-token"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Invalid refresh token");

        verifyNoInteractions(jwtService);
        verify(refreshTokenService, never()).store(any(), anyString());
    }

    @Test
    void refresh_validToken_consumesOldTokenBeforeStoringNewOne() {
        User user = existingUser();
        when(refreshTokenService.consume("old-token")).thenReturn(user);
        givenTokenGeneration();

        AuthResponse response = authService.refresh("old-token");

        assertThat(response.refreshToken()).isEqualTo("refresh-token");

        InOrder order = inOrder(refreshTokenService);
        order.verify(refreshTokenService).consume("old-token");
        order.verify(refreshTokenService).store(user, "refresh-token");
    }

    // =====================================================
    // logout
    // =====================================================

    @Test
    void logout_revokesTheGivenToken() {
        authService.logout("some-token");

        verify(refreshTokenService).revoke("some-token");
    }

    // =====================================================
    // Google login
    // =====================================================

    @Test
    void loginWithOAuth_newUser_createsGoogleUserWithUserRole() {
        when(userRepository.findByEmail("g@test.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        givenTokenGeneration();

        authService.loginWithOAuth("g@test.com", "Google Person");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();

        assertThat(saved.getEmail()).isEqualTo("g@test.com");
        assertThat(saved.getName()).isEqualTo("Google Person");
        assertThat(saved.getProvider()).isEqualTo("GOOGLE");
        assertThat(saved.getRole()).isEqualTo(Role.USER);
        assertThat(saved.getPassword()).isNull();
        verify(refreshTokenService).store(any(User.class), eq("refresh-token"));
    }

    @Test
    void loginWithOAuth_missingName_fallsBackToEmail() {
        when(userRepository.findByEmail("g@test.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        givenTokenGeneration();

        authService.loginWithOAuth("g@test.com", null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("g@test.com");
    }

    @Test
    void loginWithOAuth_existingUser_doesNotCreateDuplicate() {
        User user = existingUser();
        when(userRepository.findByEmail("existing@test.com")).thenReturn(Optional.of(user));
        givenTokenGeneration();

        authService.loginWithOAuth("existing@test.com", "Whatever");

        verify(userRepository, never()).save(any());
        verify(refreshTokenService).store(user, "refresh-token");
    }
}