package com.pulsegrid.controlplane.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
public class UserSettingsController {
    private final UserSettingsService settings;
    private final AuthUserRepository users;
    private final SecurityContextRepository securityContexts;

    public UserSettingsController(UserSettingsService settings, AuthUserRepository users,
            SecurityContextRepository securityContexts) {
        this.settings = settings;
        this.users = users;
        this.securityContexts = securityContexts;
    }
    @GetMapping("/api/settings") public UserSettingsService.Settings get(@AuthenticationPrincipal PulseGridPrincipal p) { return settings.get(p.userId()); }
    @PutMapping("/api/settings") public UserSettingsService.Settings put(@AuthenticationPrincipal PulseGridPrincipal p,
            @Valid @RequestBody UserSettingsService.Settings body) { return settings.update(p.userId(), body); }

    @PutMapping("/api/profile")
    public AuthController.CurrentUser profile(@AuthenticationPrincipal PulseGridPrincipal p, @Valid @RequestBody ProfileRequest body,
            jakarta.servlet.http.HttpServletRequest request, jakarta.servlet.http.HttpServletResponse response) {
        String avatar = normalizeAvatar(body.avatarUrl());
        PulseGridPrincipal updated = users.updateProfile(p.userId(), body.displayName().trim(), avatar);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new PreAuthenticatedAuthenticationToken(updated, null, updated.getAuthorities()));
        SecurityContextHolder.setContext(context);
        securityContexts.saveContext(context, request, response);
        return AuthController.CurrentUser.from(updated);
    }

    private String normalizeAvatar(String avatar) {
        if (avatar == null || avatar.isBlank()) return null;
        URI uri;
        try { uri = URI.create(avatar.trim()); } catch (IllegalArgumentException ex) { throw new com.pulsegrid.controlplane.api.BadRequestException("Avatar URL is invalid."); }
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !("http".equalsIgnoreCase(uri.getScheme()) && "localhost".equalsIgnoreCase(uri.getHost())))
            throw new com.pulsegrid.controlplane.api.BadRequestException("Avatar URL must use HTTPS.");
        return uri.toString();
    }

    public record ProfileRequest(@NotBlank @Size(max=100) String displayName, @Size(max=2048) String avatarUrl) {}
}
