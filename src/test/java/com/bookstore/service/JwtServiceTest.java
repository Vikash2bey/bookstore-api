package com.bookstore.service;

import com.bookstore.service.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    @Test
    void rejectsMissingMalformedAndShortKeys() {
        for (String secret : new String[] {null, "", "bookstore-secret-key-dev", "not-base64!", "YWJj"}) {
            assertThatThrownBy(() -> new JwtService(secret, 60000))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Base64-encoded key of at least 32 bytes");
        }
    }

    @Test
    void signsAndValidatesWithConfiguredKey() {
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        JwtService jwt = new JwtService(secret, 60000);
        var user = User.withUsername("reader").password("unused").authorities("USER").build();
        String token = jwt.generateToken(user);

        assertThat(jwt.extractUsername(token)).isEqualTo("reader");
        assertThat(jwt.isTokenValid(token, user)).isTrue();
    }
}
