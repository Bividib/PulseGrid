package com.pulsegrid.controlplane.auth;

/**
 * Common application-principal contract for OAuth 2.0 and OpenID Connect logins.
 */
public interface PulseGridAuthenticatedUser {
    PulseGridPrincipal user();
}
