package com.pulsegrid.controlplane.auth;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

@Service
public class OAuthAccountService {
    private static final Set<String> SUPPORTED_PROVIDERS = Set.of("google", "github");

    private final AuthUserRepository users;

    public OAuthAccountService(AuthUserRepository users) {
        this.users = users;
    }

    @Transactional
    public PulseGridPrincipal resolve(String provider, String subject, String verifiedEmail, String name, String avatar) {
        String normalizedProvider = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_PROVIDERS.contains(normalizedProvider) || subject == null || subject.isBlank()
                || verifiedEmail == null || verifiedEmail.isBlank()) {
            throw oauthFailure("invalid_identity", "The OAuth provider returned an invalid identity.");
        }
        String normalizedEmail = AuthUserRepository.normalize(verifiedEmail);

        return users.findByOAuth(normalizedProvider, subject).orElseGet(() -> {
            String displayName = name == null || name.isBlank() ? normalizedEmail : name.trim();
            PulseGridPrincipal candidate = users.findByNormalizedEmail(normalizedEmail)
                    .orElseGet(() -> users.createOAuth(displayName, normalizedEmail, avatar));
            users.linkOAuth(candidate.userId(), normalizedProvider, subject, normalizedEmail);
            return users.findByOAuth(normalizedProvider, subject)
                    .orElseThrow(() -> oauthFailure("identity_conflict", "The OAuth identity could not be linked safely."));
        });
    }

    private OAuth2AuthenticationException oauthFailure(String code, String message) {
        return new OAuth2AuthenticationException(new OAuth2Error(code), message);
    }
}
