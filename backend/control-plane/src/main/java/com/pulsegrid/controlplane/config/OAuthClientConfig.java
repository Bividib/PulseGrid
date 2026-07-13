package com.pulsegrid.controlplane.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;

@Configuration
@ConditionalOnExpression("${pulsegrid.security.oauth-google-enabled:false} || ${pulsegrid.security.oauth-github-enabled:false}")
public class OAuthClientConfig {
    @Bean
    ClientRegistrationRepository clientRegistrationRepository(
            @Value("${pulsegrid.security.oauth-google-enabled:false}") boolean google,
            @Value("${pulsegrid.security.oauth-github-enabled:false}") boolean github,
            @Value("${GOOGLE_CLIENT_ID:}") String googleId,
            @Value("${GOOGLE_CLIENT_SECRET:}") String googleSecret,
            @Value("${GITHUB_CLIENT_ID:}") String githubId,
            @Value("${GITHUB_CLIENT_SECRET:}") String githubSecret,
            @Value("${PULSEGRID_OAUTH_REDIRECT_BASE_URL:}") String redirectBaseUrl) {
        List<ClientRegistration> registrations = new ArrayList<>();
        if (google) {
            registrations.add(require(CommonOAuth2Provider.GOOGLE, "google", googleId, googleSecret, redirectBaseUrl)
                    .scope("openid", "profile", "email")
                    .build());
        }
        if (github) {
            registrations.add(require(CommonOAuth2Provider.GITHUB, "github", githubId, githubSecret, redirectBaseUrl)
                    .scope("read:user", "user:email")
                    .build());
        }
        return new InMemoryClientRegistrationRepository(registrations);
    }

    private ClientRegistration.Builder require(
            CommonOAuth2Provider provider,
            String registrationId,
            String clientId,
            String clientSecret,
            String redirectBaseUrl) {
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw new IllegalStateException("OAuth " + registrationId + " is enabled but credentials are missing.");
        }
        ClientRegistration.Builder registration = provider.getBuilder(registrationId)
                .clientId(clientId)
                .clientSecret(clientSecret);
        if (!redirectBaseUrl.isBlank()) {
            String baseUrl = redirectBaseUrl.endsWith("/")
                    ? redirectBaseUrl.substring(0, redirectBaseUrl.length() - 1)
                    : redirectBaseUrl;
            registration.redirectUri(baseUrl + "/login/oauth2/code/" + registrationId);
        }
        return registration;
    }
}
