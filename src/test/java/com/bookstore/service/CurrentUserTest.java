package com.bookstore.service;

import com.bookstore.common.exception.ResourceNotFoundException;
import com.bookstore.common.exception.UnauthorizedException;
import com.bookstore.entity.User;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CurrentUserTest {

    private final UserRepository users = mock(UserRepository.class);
    private final CurrentUser currentUser = new CurrentUser(users);

    @Test
    void resolvesIdFromAuthenticatedName() {
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                "user@example.com", null, AuthorityUtils.createAuthorityList("ROLE_USER"));
        User user = new User();
        user.setId(42L);
        when(users.findByEmail("user@example.com")).thenReturn(Optional.of(user));

        assertThat(currentUser.id(authentication)).isEqualTo(42L);
    }

    @Test
    void rejectsMissingUnauthenticatedAndAnonymousPrincipals() {
        var unauthenticated = UsernamePasswordAuthenticationToken.unauthenticated("user@example.com", null);
        var anonymous = new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));

        assertThatThrownBy(() -> currentUser.id(null)).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> currentUser.id(unauthenticated)).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> currentUser.id(anonymous)).isInstanceOf(UnauthorizedException.class);
        verifyNoInteractions(users);
    }

    @Test
    void propagatesMissingUserError() {
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                "missing@example.com", null, AuthorityUtils.createAuthorityList("ROLE_USER"));
        when(users.findByEmail("missing@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> currentUser.id(authentication)).isInstanceOf(ResourceNotFoundException.class);
    }
}
