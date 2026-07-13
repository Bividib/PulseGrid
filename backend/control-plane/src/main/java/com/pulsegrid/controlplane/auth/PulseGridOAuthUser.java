package com.pulsegrid.controlplane.auth;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record PulseGridOAuthUser(
        PulseGridPrincipal user,
        Map<String, Object> attributes,
        String nameAttributeKey
) implements OAuth2User, PulseGridAuthenticatedUser {
    public PulseGridOAuthUser {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(attributes, "attributes");
        Objects.requireNonNull(nameAttributeKey, "nameAttributeKey");
        // Provider profile payloads may legitimately contain null-valued optional
        // fields (GitHub's bio is a common example). Map.copyOf rejects those.
        attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return user.getAuthorities();
    }

    @Override
    public String getName() {
        return String.valueOf(attributes.get(nameAttributeKey));
    }
}
