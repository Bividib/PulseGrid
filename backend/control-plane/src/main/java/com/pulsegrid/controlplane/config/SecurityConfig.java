package com.pulsegrid.controlplane.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.controlplane.api.ApiErrorResponse;
import com.pulsegrid.controlplane.auth.AuthUserRepository;
import com.pulsegrid.controlplane.auth.OAuthSessionSuccessHandler;
import com.pulsegrid.controlplane.auth.VerifiedEmailOAuth2UserService;
import com.pulsegrid.controlplane.auth.VerifiedEmailOidcUserService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.session.web.http.DefaultCookieSerializer;

import java.util.Map;
import java.util.Set;

@Configuration
public class SecurityConfig {
    private static final Set<String> PUBLIC_OAUTH_ERROR_CODES = Set.of(
            "unverified_email",
            "provider_unavailable"
    );

    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean
    DaoAuthenticationProvider authenticationProvider(AuthUserRepository users, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(encoder);
        provider.setHideUserNotFoundExceptions(true);
        return provider;
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    DefaultCookieSerializer cookieSerializer(
            @Value("${pulsegrid.security.cookie-name:pulsegrid_session}") String name,
            @Value("${pulsegrid.security.cookie-secure:false}") boolean secure) {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setCookieName(name);
        serializer.setCookiePath("/");
        serializer.setUseHttpOnlyCookie(true);
        serializer.setUseSecureCookie(secure);
        serializer.setSameSite("Lax");
        return serializer;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper mapper,
            ObjectProvider<ClientRegistrationRepository> registrations,
            VerifiedEmailOAuth2UserService oauthUsers, VerifiedEmailOidcUserService oidcUsers,
            OAuthSessionSuccessHandler oauthSuccess,
            SecurityContextRepository securityContexts) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/csrf", "/api/auth/options", "/api/auth/register", "/api/auth/login",
                                "/oauth2/**", "/login/oauth2/**", "/actuator/health", "/error").permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.csrfTokenRepository(new org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository()))
                .securityContext(context -> context.securityContextRepository(securityContexts))
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.migrateSession()))
                .formLogin(form -> form.disable()).httpBasic(basic -> basic.disable())
                .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; connect-src 'self' ws: wss:; img-src 'self' data: https:; style-src 'self' 'unsafe-inline'; script-src 'self'")))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ex) -> write(mapper, response, 401,
                                new ApiErrorResponse("auth.required", "Authentication is required.", Map.of())))
                        .accessDeniedHandler((request, response, ex) -> write(mapper, response, 403,
                                new ApiErrorResponse("security.access_denied", "Access is denied.", Map.of()))))
                .logout(logout -> logout.disable());
        if (registrations.getIfAvailable() != null) {
            http.oauth2Login(oauth -> oauth.userInfoEndpoint(info -> info
                            .userService(oauthUsers)
                            .oidcUserService(oidcUsers))
                    .successHandler(oauthSuccess)
                    .failureHandler((request,response,error)->response.sendRedirect(
                            "/#/signin?oauthError=" + oauthErrorCode(error))));
        }
        return http.build();
    }

    static String oauthErrorCode(AuthenticationException error) {
        if (error instanceof OAuth2AuthenticationException oauthError
                && PUBLIC_OAUTH_ERROR_CODES.contains(oauthError.getError().getErrorCode())) {
            return oauthError.getError().getErrorCode();
        }
        return "authentication_failed";
    }

    private static void write(ObjectMapper mapper, jakarta.servlet.http.HttpServletResponse response, int status,
                              ApiErrorResponse body) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        mapper.writeValue(response.getOutputStream(), body);
    }
}
