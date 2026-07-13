package com.pulsegrid.controlplane.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final boolean registration;
    private final boolean google;
    private final boolean github;

    public AuthController(AuthService authService,
            @Value("${pulsegrid.security.registration-enabled:true}") boolean registration,
            ObjectProvider<ClientRegistrationRepository> registrations) {
        this.authService = authService; this.registration = registration;
        ClientRegistrationRepository repository=registrations.getIfAvailable();
        this.google = repository!=null && repository.findByRegistrationId("google")!=null;
        this.github = repository!=null && repository.findByRegistrationId("github")!=null;
    }

    @GetMapping("/csrf") public CsrfResponse csrf(CsrfToken token) { return new CsrfResponse(token.getHeaderName(), token.getToken()); }
    @GetMapping("/options") public AuthOptions options() { return new AuthOptions(true, registration, google, github); }
    @GetMapping("/me") public CurrentUser me(@AuthenticationPrincipal PulseGridPrincipal principal) { return CurrentUser.from(principal); }

    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    public CurrentUser register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request, HttpServletResponse response) {
        return CurrentUser.from(authService.register(body.displayName(), body.email(), body.password(), request, response));
    }

    @PostMapping("/login")
    public CurrentUser login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        return CurrentUser.from(authService.login(body.email(), body.password(), request, response));
    }

    @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        new org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler()
                .logout(request, response, org.springframework.security.core.context.SecurityContextHolder
                        .getContext().getAuthentication());
    }

    public record CsrfResponse(String headerName, String token) {}
    public record AuthOptions(boolean password, boolean registration, boolean google, boolean github) {}
    public record RegisterRequest(@NotBlank @Size(max=100) String displayName, @NotBlank @Email @Size(max=254) String email,
                                  @NotBlank @Size(min=8,max=72) String password) {}
    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}
    public record CurrentUser(java.util.UUID id, String displayName, String email, String avatarUrl) {
        static CurrentUser from(PulseGridPrincipal p) { return new CurrentUser(p.userId(), p.displayName(), p.email(), p.avatarUrl()); }
    }
}
