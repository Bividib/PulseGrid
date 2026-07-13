package com.pulsegrid.common.security;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

public final class AllowedImagePolicy {
    private final List<Pattern> patterns;
    public AllowedImagePolicy(String configuredPatterns) {
        patterns = Arrays.stream(configuredPatterns == null ? new String[0] : configuredPatterns.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).map(Pattern::compile).toList();
    }
    public boolean allows(String image) { return image != null && (patterns.isEmpty() || patterns.stream().anyMatch(p -> p.matcher(image).matches())); }
    public boolean configured() { return !patterns.isEmpty(); }
}
