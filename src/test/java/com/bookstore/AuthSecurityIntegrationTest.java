package com.bookstore;

import com.bookstore.dto.auth.RegisterRequest;
import com.bookstore.entity.User;
import com.bookstore.security.JwtService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import java.util.Date;
import java.util.Base64;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthSecurityIntegrationTest extends IntegrationTestSupport {

    @Autowired
    JwtService jwtService;

    @org.springframework.beans.factory.annotation.Value("${app.security.jwt.secret}")
    String jwtSecret;

    @Test
    void registerLoginAndListBooks() throws Exception {
        RegisterRequest request = new RegisterRequest("Alice", "alice@example.com", "password123");

        String registerJson = objectMapper.writeValueAsString(request);
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value("alice@example.com"));

        mockMvc.perform(get("/api/v1/books"))
                .andExpect(status().isOk());
    }

    @Test
    void registrationDetectsDuplicateEmailRegardlessOfCase() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("First User", "same@example.com", "password123"))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Second User", "SAME@example.com", "password123"))))
                .andExpect(status().isConflict());
    }

    @Test
    void malformedBearerTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/cart").header("Authorization", "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidBearerTokensReturnSafeJsonOnPublicAndProtectedRoutes() throws Exception {
        var key = Keys.hmacShaKeyFor(Base64.getDecoder().decode(jwtSecret));
        String expired = Jwts.builder().subject("user@example.com")
                .expiration(new Date(System.currentTimeMillis() - 60000))
                .signWith(key).compact();
        String deletedUser = jwtService.generateToken(
                org.springframework.security.core.userdetails.User.withUsername("deleted@example.com")
                        .password("unused").authorities("ROLE_USER").build());
        String noSubject = Jwts.builder().expiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(key).compact();

        for (String token : java.util.List.of("invalid-token", "", expired, deletedUser, noSubject)) {
            for (String path : java.util.List.of("/api/v1/cart", "/api/v1/books")) {
                String body = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                        .andExpect(status().isUnauthorized())
                        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                                .contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                        .andExpect(jsonPath("$.timestamp").isNotEmpty())
                        .andExpect(jsonPath("$.success").value(false))
                        .andExpect(jsonPath("$.message").value("Invalid authentication token"))
                        .andReturn().getResponse().getContentAsString();
                assertThat(objectMapper.readTree(body).size()).isEqualTo(4);
                assertThat(body).doesNotContain("Exception", "stackTrace", "deleted@example.com");
                if (!token.isEmpty()) {
                    assertThat(body).doesNotContain(token);
                }
            }
        }
    }
}
