package com.projet.collab.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.projet.collab.repository.UserRepository;
import com.projet.collab.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthIT extends AbstractIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private JwtUtil jwtUtil;

    @Test
    void register_persistsUserWithHashedPasswordAndReturnsValidToken() throws Exception {
        JsonNode response = register("alice");

        String token = response.get("token").asText();
        assertThat(jwtUtil.extractEmail(token)).isEqualTo("alice@example.com");
        assertThat(response.get("user").get("role").asText()).isEqualTo("MEMBER");

        var stored = userRepository.findByEmail("alice@example.com").orElseThrow();
        assertThat(stored.getPassword()).isNotEqualTo("secret123").startsWith("$2");
        assertThat(mongoTemplate.getCollection("audit_logs").countDocuments()).isEqualTo(1);
    }

    @Test
    void register_rejectsDuplicateEmail() throws Exception {
        register("alice");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", "alice2", "email", "alice@example.com", "password", "secret123"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Cet email est déjà utilisé"));
    }

    @Test
    void register_validatesPayload() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", "al", "email", "pas-un-email", "password", "123"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("email")))
                .andExpect(jsonPath("$.message", containsString("password")))
                .andExpect(jsonPath("$.message", containsString("username")));
    }

    @Test
    void login_succeedsWithCorrectPassword() throws Exception {
        register("alice");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "alice@example.com", "password", "secret123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value("alice@example.com"));
    }

    @Test
    void login_failsWithWrongPassword() throws Exception {
        register("alice");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "alice@example.com", "password", "mauvais"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Email ou mot de passe incorrect"));
    }
}
