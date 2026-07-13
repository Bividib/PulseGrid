package com.pulsegrid.controlplane.auth;

import com.pulsegrid.controlplane.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthSecurityWebTest {
    @Autowired MockMvc mvc;
    @MockBean AuthService authService;
    @MockBean AuthUserRepository users;
    @MockBean AuthenticationManager authenticationManager;
    @MockBean VerifiedEmailOAuth2UserService oauthUsers;
    @MockBean VerifiedEmailOidcUserService oidcUsers;
    @MockBean OAuthSessionSuccessHandler oauthSuccess;

    @Test
    void csrfEndpointBootstrapsAnonymousBrowserMutations() throws Exception {
        mvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void loginWithoutCsrfIsRejectedUsingSharedEnvelope() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content("{\"email\":\"ada@example.test\",\"password\":\"PulseGrid!2026\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("security.access_denied"));
    }

    @Test
    void meReturnsTypedAuthenticatedPrincipal() throws Exception {
        PulseGridPrincipal principal = new PulseGridPrincipal(UUID.randomUUID(), "Ada", "ada@example.test", "hash", null);
        mvc.perform(get("/api/auth/me").with(user(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Ada"))
                .andExpect(jsonPath("$.email").value("ada@example.test"));
    }
}
