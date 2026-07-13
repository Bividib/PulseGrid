package com.pulsegrid.controlplane.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.context.SecurityContextRepository;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OAuthPrincipalRegressionTest {
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void githubPrincipalAcceptsNullableOptionalProviderAttributes() {
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("id", 42L);
        attributes.put("bio", null);

        PulseGridOAuthUser user = new PulseGridOAuthUser(principal(), attributes, "id");

        assertThat(user.getName()).isEqualTo("42");
        assertThat(user.getAttributes()).containsEntry("bio", null);
    }

    @Test
    void googleOidcServiceResolvesAndWrapsApplicationPrincipal() {
        OAuthAccountService accounts = mock(OAuthAccountService.class);
        @SuppressWarnings("unchecked")
        OAuth2UserService<OidcUserRequest, OidcUser> delegate = mock(OAuth2UserService.class);
        OidcUserRequest request = mock(OidcUserRequest.class);
        ClientRegistration registration = mock(ClientRegistration.class);
        OidcUser providerUser = mock(OidcUser.class);
        PulseGridPrincipal principal = principal();

        when(request.getClientRegistration()).thenReturn(registration);
        when(registration.getRegistrationId()).thenReturn("google");
        when(delegate.loadUser(request)).thenReturn(providerUser);
        when(providerUser.getClaims()).thenReturn(Map.of(
                "sub", "google-subject",
                "email", "ada@example.test",
                "email_verified", true,
                "name", "Ada Lovelace",
                "picture", "https://example.test/avatar.png"));
        when(accounts.resolve("google", "google-subject", "ada@example.test", "Ada Lovelace",
                "https://example.test/avatar.png")).thenReturn(principal);

        OidcUser result = new VerifiedEmailOidcUserService(accounts, delegate).loadUser(request);

        assertThat(result).isInstanceOf(PulseGridOidcUser.class);
        assertThat(((PulseGridAuthenticatedUser) result).user()).isEqualTo(principal);
    }

    @Test
    void successHandlerAcceptsOidcPrincipalAndPersistsTypedSession() throws Exception {
        SecurityContextRepository repository = mock(SecurityContextRepository.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        OidcUser providerUser = mock(OidcUser.class);
        PulseGridPrincipal principal = principal();
        PulseGridOidcUser oidcUser = new PulseGridOidcUser(principal, providerUser);

        new OAuthSessionSuccessHandler(repository).onAuthenticationSuccess(
                request, response, new TestingAuthenticationToken(oidcUser, null));

        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isEqualTo(principal);
        verify(repository).saveContext(SecurityContextHolder.getContext(), request, response);
        verify(response).sendRedirect("/#/auth/callback");
    }

    private PulseGridPrincipal principal() {
        return new PulseGridPrincipal(UUID.randomUUID(), "Ada", "ada@example.test", null, null);
    }
}
