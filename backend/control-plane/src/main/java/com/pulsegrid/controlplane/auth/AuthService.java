package com.pulsegrid.controlplane.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class AuthService {
    private final AuthUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final boolean registrationEnabled;
    private final HttpSessionSecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public AuthService(AuthUserRepository users, PasswordEncoder passwordEncoder, AuthenticationManager authenticationManager,
                       @Value("${pulsegrid.security.registration-enabled:true}") boolean registrationEnabled) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.registrationEnabled = registrationEnabled;
    }

    @Transactional
    public PulseGridPrincipal register(String displayName, String email, String password,
                                       HttpServletRequest request, HttpServletResponse response) {
        if (!registrationEnabled) throw new AuthException(HttpStatus.FORBIDDEN, "auth.registration_disabled", "Registration is disabled.", Map.of());
        try {
            PulseGridPrincipal principal = users.create(displayName.trim(), email, passwordEncoder.encode(password));
            establish(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()), request, response);
            return principal;
        } catch (DataIntegrityViolationException ex) {
            throw new AuthException(HttpStatus.CONFLICT, "auth.email_exists", "An account already uses this email.", Map.of("email", "Already registered"));
        }
    }

    public PulseGridPrincipal login(String email, String password, HttpServletRequest request, HttpServletResponse response) {
        try {
            Authentication auth = authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(AuthUserRepository.normalize(email), password));
            establish(auth, request, response);
            return (PulseGridPrincipal) auth.getPrincipal();
        } catch (org.springframework.security.core.AuthenticationException ex) {
            throw new AuthException(HttpStatus.UNAUTHORIZED, "auth.invalid_credentials", "Email or password is incorrect.", Map.of());
        }
    }

    private void establish(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        if (request.getSession(false) == null) request.getSession(true);
        else request.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
    }
}
