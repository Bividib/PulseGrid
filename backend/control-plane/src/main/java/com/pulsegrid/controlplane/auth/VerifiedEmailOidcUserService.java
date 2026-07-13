package com.pulsegrid.controlplane.auth;

import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class VerifiedEmailOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {
    private final OAuth2UserService<OidcUserRequest, OidcUser> delegate;
    private final OAuthAccountService accounts;

    @Autowired
    public VerifiedEmailOidcUserService(OAuthAccountService accounts) {
        this(accounts, new OidcUserService());
    }

    VerifiedEmailOidcUserService(OAuthAccountService accounts,
            OAuth2UserService<OidcUserRequest, OidcUser> delegate) {
        this.accounts = accounts;
        this.delegate = delegate;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest request) throws OAuth2AuthenticationException {
        OidcUser raw = delegate.loadUser(request);
        String provider = request.getClientRegistration().getRegistrationId();
        if (!"google".equals(provider)) {
            throw failure("invalid_identity", "The OpenID Connect provider is not supported.");
        }

        Map<String, Object> claims = raw.getClaims();
        String subject = string(claims.get("sub"));
        String email = string(claims.get("email"));
        boolean verified = Boolean.TRUE.equals(claims.get("email_verified"));
        if (subject == null || subject.isBlank()) {
            throw failure("invalid_identity", "The OpenID Connect provider did not return an account identifier.");
        }
        if (email == null || email.isBlank() || !verified) {
            throw failure("unverified_email", "A verified email is required.");
        }

        PulseGridPrincipal user = accounts.resolve(provider, subject, email,
                string(claims.get("name")), string(claims.get("picture")));
        return new PulseGridOidcUser(user, raw);
    }

    private OAuth2AuthenticationException failure(String code, String message) {
        return new OAuth2AuthenticationException(new OAuth2Error(code), message);
    }

    private String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
