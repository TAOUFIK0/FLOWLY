package com.projet.collab.service;

import com.projet.collab.dto.request.LoginRequest;
import com.projet.collab.dto.request.RegisterRequest;
import com.projet.collab.dto.response.AuthResponse;
import com.projet.collab.model.Role;
import com.projet.collab.model.User;
import com.projet.collab.repository.UserRepository;
import com.projet.collab.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private AuditLogService auditLogService;

    @InjectMocks private AuthService authService;

    private static RegisterRequest registerRequest() {
        RegisterRequest r = new RegisterRequest();
        r.setUsername("alice");
        r.setEmail("alice@example.com");
        r.setPassword("secret123");
        return r;
    }

    private static LoginRequest loginRequest(String password) {
        LoginRequest r = new LoginRequest();
        r.setEmail("alice@example.com");
        r.setPassword(password);
        return r;
    }

    private static User storedUser() {
        User u = new User();
        u.setId("u1");
        u.setUsername("alice");
        u.setEmail("alice@example.com");
        u.setPassword("HASH");
        u.setRole(Role.MEMBER);
        return u;
    }

    @Test
    void register_savesUserWithEncodedPasswordAndReturnsToken() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(userRepository.existsByUsername("alice")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("HASH");
        when(jwtUtil.generateToken("alice@example.com", "MEMBER")).thenReturn("TOKEN");

        AuthResponse response = authService.register(registerRequest());

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertThat(saved.getValue().getPassword()).isEqualTo("HASH");
        assertThat(saved.getValue().getRole()).isEqualTo(Role.MEMBER);
        assertThat(response.getToken()).isEqualTo("TOKEN");
        assertThat(response.getUser().getEmail()).isEqualTo("alice@example.com");
        verify(auditLogService).log(any(), eq("REGISTER"), eq("USER"), any());
    }

    @Test
    void register_rejectsDuplicateEmail() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(registerRequest()))
                .hasMessage("Cet email est déjà utilisé");
        verify(userRepository, never()).save(any());
    }

    @Test
    void register_rejectsDuplicateUsername() {
        when(userRepository.existsByEmail(anyString())).thenReturn(false);
        when(userRepository.existsByUsername("alice")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(registerRequest()))
                .hasMessage("Ce nom d'utilisateur est déjà pris");
        verify(userRepository, never()).save(any());
    }

    @Test
    void login_returnsTokenForValidCredentials() {
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(storedUser()));
        when(passwordEncoder.matches("secret123", "HASH")).thenReturn(true);
        when(jwtUtil.generateToken("alice@example.com", "MEMBER")).thenReturn("TOKEN");

        AuthResponse response = authService.login(loginRequest("secret123"));

        assertThat(response.getToken()).isEqualTo("TOKEN");
        verify(auditLogService).log("u1", "LOGIN", "USER", "u1");
    }

    @Test
    void login_rejectsUnknownEmail() {
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(loginRequest("secret123")))
                .hasMessage("Email ou mot de passe incorrect");
    }

    @Test
    void login_rejectsWrongPassword() {
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(storedUser()));
        when(passwordEncoder.matches("mauvais", "HASH")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(loginRequest("mauvais")))
                .hasMessage("Email ou mot de passe incorrect");
        verify(jwtUtil, never()).generateToken(anyString(), anyString());
    }
}
