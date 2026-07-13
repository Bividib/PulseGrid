package com.pulsegrid.controlplane.auth;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

@Component
public class OAuthSessionSuccessHandler implements AuthenticationSuccessHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(OAuthSessionSuccessHandler.class);
    private final SecurityContextRepository repository;

    public OAuthSessionSuccessHandler(SecurityContextRepository repository) {
        this.repository = repository;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) throws IOException, ServletException {
        if (!(authentication.getPrincipal() instanceof PulseGridAuthenticatedUser authenticatedUser)) {
            LOGGER.error("OAuth login completed without a PulseGrid application principal");
            SecurityContextHolder.clearContext();
            response.sendRedirect("/#/signin?oauthError=authentication_failed");
            return;
        }

        PulseGridPrincipal user = authenticatedUser.user();
        Authentication typed = new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(typed);
        SecurityContextHolder.setContext(context);
        repository.saveContext(context, request, response);
        response.sendRedirect("/#/auth/callback");
    }
}
