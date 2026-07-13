package com.pulsegrid.controlplane.auth;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;

@Service
public class VerifiedEmailOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {
    private final DefaultOAuth2UserService delegate = new DefaultOAuth2UserService();
    private final OAuthAccountService accounts;
    private final RestClient http = RestClient.create();

    public VerifiedEmailOAuth2UserService(OAuthAccountService accounts) {
        this.accounts = accounts;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        OAuth2User raw = delegate.loadUser(request);
        String provider = request.getClientRegistration().getRegistrationId();
        Map<String, Object> attributes = raw.getAttributes();
        String subjectKey = provider.equals("google") ? "sub" : "id";
        String subject = string(attributes.get(subjectKey));
        if (subject == null || subject.isBlank()) {
            throw failure("invalid_identity", "The OAuth provider did not return an account identifier.");
        }

        String email = provider.equals("github") ? githubEmail(request) : string(attributes.get("email"));
        boolean verified = provider.equals("github") || Boolean.TRUE.equals(attributes.get("email_verified"));
        if (email == null || email.isBlank() || !verified) {
            throw failure("unverified_email", "A verified email is required.");
        }

        PulseGridPrincipal user = accounts.resolve(provider, subject, email, string(attributes.get("name")),
                string(attributes.get(provider.equals("google") ? "picture" : "avatar_url")));
        return new PulseGridOAuthUser(user, attributes, subjectKey);
    }

    private String githubEmail(OAuth2UserRequest request) {
        try {
            JsonNode rows = http.get().uri("https://api.github.com/user/emails")
                    .header("Authorization", "Bearer " + request.getAccessToken().getTokenValue())
                    .retrieve().body(JsonNode.class);
            if (rows != null) {
                for (JsonNode row : rows) {
                    if (row.path("primary").asBoolean() && row.path("verified").asBoolean()) {
                        String email = row.path("email").asText(null);
                        if (email != null && !email.isBlank()) {
                            return email;
                        }
                    }
                }
            }
            return null;
        } catch (RestClientException exception) {
            throw failure("provider_unavailable", "The OAuth provider email lookup failed.");
        }
    }

    private OAuth2AuthenticationException failure(String code, String message) {
        return new OAuth2AuthenticationException(new OAuth2Error(code), message);
    }

    private String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
