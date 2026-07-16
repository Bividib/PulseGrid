package com.pulsegrid.controlplane.auth;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.controlplane.api.BadRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

@Service
public class UserSettingsService {
    private final NamedParameterJdbcTemplate jdbc;
    private final int maxTimeout;
    private final int maxRetries;

    public UserSettingsService(NamedParameterJdbcTemplate jdbc,
            @Value("${pulsegrid.admission.max-timeout-seconds:86400}") int maxTimeout,
            @Value("${pulsegrid.admission.max-retries:10}") int maxRetries) {
        this.jdbc = jdbc; this.maxTimeout = maxTimeout; this.maxRetries = maxRetries;
    }

    public Settings get(UUID userId) {
        return jdbc.query("""
                SELECT default_preferred_region, default_region_mode, default_timeout_seconds, default_max_retries, theme
                FROM user_settings WHERE user_id=:id
                """, new MapSqlParameterSource("id", userId), (rs, row) -> new Settings(
                rs.getString("default_preferred_region"), RegionMode.valueOf(rs.getString("default_region_mode")),
                rs.getInt("default_timeout_seconds"), rs.getInt("default_max_retries"), rs.getString("theme"))).stream().findFirst()
                .orElseGet(() -> new Settings(null, RegionMode.ANY, 60, 1, "system"));
    }

    @Transactional
    public Settings update(UUID userId, Settings value) {
        if (value.defaultTimeoutSeconds() < 1 || value.defaultTimeoutSeconds() > maxTimeout) throw new BadRequestException("Default timeout is outside the allowed range.");
        if (value.defaultMaxRetries() < 0 || value.defaultMaxRetries() > maxRetries) throw new BadRequestException("Default retries are outside the allowed range.");
        if (value.defaultRegionMode() == RegionMode.REQUIRE && blank(value.defaultPreferredRegion())) throw new BadRequestException("A preferred region is required for REQUIRE mode.");
        if (!java.util.Set.of("light","dark","system").contains(value.theme())) throw new BadRequestException("Theme must be light, dark, or system.");
        if (!blank(value.defaultPreferredRegion()) && jdbc.queryForObject("SELECT count(*) FROM clusters WHERE region=:region",
                new MapSqlParameterSource("region", value.defaultPreferredRegion().trim()), Integer.class) == 0) throw new BadRequestException("Unknown preferred region.");
        jdbc.update("""
                INSERT INTO user_settings(user_id, default_preferred_region, default_region_mode, default_timeout_seconds, default_max_retries, theme)
                VALUES (:id,:region,:mode,:timeout,:retries,:theme)
                ON CONFLICT (user_id) DO UPDATE SET default_preferred_region=excluded.default_preferred_region,
                  default_region_mode=excluded.default_region_mode, default_timeout_seconds=excluded.default_timeout_seconds,
                  default_max_retries=excluded.default_max_retries, theme=excluded.theme, updated_at=now()
                """, new MapSqlParameterSource().addValue("id", userId).addValue("region", blank(value.defaultPreferredRegion()) ? null : value.defaultPreferredRegion().trim())
                .addValue("mode", value.defaultRegionMode().name()).addValue("timeout", value.defaultTimeoutSeconds()).addValue("retries", value.defaultMaxRetries()).addValue("theme",value.theme()));
        return get(userId);
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
    public record Settings(
            @Size(max = 100) String defaultPreferredRegion,
            @NotNull RegionMode defaultRegionMode,
            @Min(1) int defaultTimeoutSeconds,
            @PositiveOrZero int defaultMaxRetries,
            @NotNull String theme
    ) { public Settings(String region, RegionMode mode, int timeout, int retries) { this(region,mode,timeout,retries,"system"); } }
}
