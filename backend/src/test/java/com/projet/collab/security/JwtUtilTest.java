package com.projet.collab.security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtUtilTest {

    private static final String SECRET = "UneCleDeTestSuffisammentLonguePourHS256-0123456789";

    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = newJwtUtil(SECRET, 3_600_000L);
    }

    private static JwtUtil newJwtUtil(String secret, long expiration) {
        JwtUtil util = new JwtUtil();
        ReflectionTestUtils.setField(util, "secret", secret);
        ReflectionTestUtils.setField(util, "expiration", expiration);
        return util;
    }

    @Test
    @DisplayName("Le token généré contient l'email et le rôle")
    void generateToken_containsEmailAndRole() {
        String token = jwtUtil.generateToken("alice@example.com", "MEMBER");

        assertThat(jwtUtil.extractEmail(token)).isEqualTo("alice@example.com");
        assertThat(jwtUtil.extractRole(token)).isEqualTo("MEMBER");
    }

    @Test
    void validateToken_trueForSameEmail() {
        String token = jwtUtil.generateToken("alice@example.com", "MEMBER");

        assertThat(jwtUtil.validateToken(token, "alice@example.com")).isTrue();
    }

    @Test
    void validateToken_falseForOtherEmail() {
        String token = jwtUtil.generateToken("alice@example.com", "MEMBER");

        assertThat(jwtUtil.validateToken(token, "bob@example.com")).isFalse();
    }

    @Test
    @DisplayName("Un token expiré est rejeté")
    void expiredToken_isRejected() {
        JwtUtil expiring = newJwtUtil(SECRET, -1_000L);
        String token = expiring.generateToken("alice@example.com", "MEMBER");

        assertThatThrownBy(() -> jwtUtil.validateToken(token, "alice@example.com"))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("Un token signé avec une autre clé est rejeté")
    void tokenSignedWithOtherKey_isRejected() {
        JwtUtil other = newJwtUtil("UneAutreCleSecreteTresLonguePourLeTestHS256-9876543210", 3_600_000L);
        String token = other.generateToken("alice@example.com", "MEMBER");

        assertThatThrownBy(() -> jwtUtil.extractEmail(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void malformedToken_isRejected() {
        assertThatThrownBy(() -> jwtUtil.extractEmail("pas.un.token"))
                .isInstanceOf(JwtException.class);
    }
}
