package com.pulsegrid.controlplane.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.eq;

class UserSettingsControllerTest {
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void profileUpdatePersistsTheReplacementPrincipalThroughTheSessionRepository() {
        UserSettingsService settings = mock(UserSettingsService.class);
        AuthUserRepository users = mock(AuthUserRepository.class);
        SecurityContextRepository contexts = mock(SecurityContextRepository.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        UUID userId = UUID.randomUUID();
        PulseGridPrincipal original = new PulseGridPrincipal(
                userId, "Old Name", "profile@example.test", "hash", null);
        PulseGridPrincipal updated = new PulseGridPrincipal(
                userId, "New Name", "profile@example.test", "hash", "https://example.test/avatar.png");
        when(users.updateProfile(userId, "New Name", "https://example.test/avatar.png"))
                .thenReturn(updated);
        UserSettingsController controller = new UserSettingsController(settings, users, contexts);

        AuthController.CurrentUser result = controller.profile(
                original,
                new UserSettingsController.ProfileRequest(" New Name ", "https://example.test/avatar.png"),
                request,
                response);

        ArgumentCaptor<SecurityContext> saved = ArgumentCaptor.forClass(SecurityContext.class);
        verify(contexts).saveContext(saved.capture(), eq(request), eq(response));
        assertThat(saved.getValue().getAuthentication().getPrincipal()).isEqualTo(updated);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isEqualTo(updated);
        assertThat(result.displayName()).isEqualTo("New Name");
    }
}
