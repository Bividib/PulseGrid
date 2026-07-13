package com.pulsegrid.controlplane.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigTest {
    @Test
    void preservesOnlySafeActionableOAuthErrorCodes() {
        assertThat(SecurityConfig.oauthErrorCode(oauthFailure("unverified_email")))
                .isEqualTo("unverified_email");
        assertThat(SecurityConfig.oauthErrorCode(oauthFailure("provider_unavailable")))
                .isEqualTo("provider_unavailable");
        assertThat(SecurityConfig.oauthErrorCode(oauthFailure("unsafe provider detail")))
                .isEqualTo("authentication_failed");
        assertThat(SecurityConfig.oauthErrorCode(new AuthenticationServiceException("failed")))
                .isEqualTo("authentication_failed");
    }

    private OAuth2AuthenticationException oauthFailure(String code) {
        return new OAuth2AuthenticationException(new OAuth2Error(code));
    }
}
