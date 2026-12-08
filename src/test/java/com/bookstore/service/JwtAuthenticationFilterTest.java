package com.bookstore.service;

import com.bookstore.service.security.JwtAuthenticationFilter;
import com.bookstore.service.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsFalseTokenValidationWithoutContinuingTheFilterChain() throws Exception {
        JwtService jwt = mock(JwtService.class);
        UserDetailsService users = mock(UserDetailsService.class);
        var user = org.springframework.security.core.userdetails.User.withUsername("user@example.com")
                .password("unused").authorities("ROLE_USER").build();
        when(jwt.extractUsername("token")).thenReturn("user@example.com");
        when(users.loadUserByUsername("user@example.com")).thenReturn(user);
        when(jwt.isTokenValid("token", user)).thenReturn(false);
        var filter = new JwtAuthenticationFilter(jwt, users, JsonMapper.builder().build());
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString()).contains("\"code\":\"UNAUTHORIZED\"",
                "\"message\":\"Invalid authentication token\"");
        assertThat(chain.getRequest()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
