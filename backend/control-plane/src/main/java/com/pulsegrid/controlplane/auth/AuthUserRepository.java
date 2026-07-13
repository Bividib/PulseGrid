package com.pulsegrid.controlplane.auth;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AuthUserRepository implements UserDetailsService {
    private final NamedParameterJdbcTemplate jdbc;

    public AuthUserRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        return findByEmail(email).orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    public Optional<PulseGridPrincipal> findByEmail(String email) {
        List<PulseGridPrincipal> rows = jdbc.query("""
                SELECT id, display_name, email, password_hash, avatar_url
                FROM users WHERE lower(email) = :email
                """, new MapSqlParameterSource("email", normalize(email)), (rs, row) -> new PulseGridPrincipal(
                rs.getObject("id", UUID.class), rs.getString("display_name"), rs.getString("email"),
                rs.getString("password_hash"), rs.getString("avatar_url")));
        return rows.stream().findFirst();
    }

    public PulseGridPrincipal findById(UUID id) {
        return jdbc.query("""
                SELECT id, display_name, email, password_hash, avatar_url FROM users WHERE id = :id
                """, new MapSqlParameterSource("id", id), (rs, row) -> new PulseGridPrincipal(
                rs.getObject("id", UUID.class), rs.getString("display_name"), rs.getString("email"),
                rs.getString("password_hash"), rs.getString("avatar_url"))).stream().findFirst()
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }

    public PulseGridPrincipal create(String displayName, String email, String passwordHash) {
        UUID id = UUID.randomUUID();
        String normalized = normalize(email);
        jdbc.update("""
                INSERT INTO users(id, username, email, password_hash, display_name)
                VALUES (:id, :username, :email, :passwordHash, :displayName)
                """, new MapSqlParameterSource().addValue("id", id).addValue("username", normalized)
                .addValue("email", normalized).addValue("passwordHash", passwordHash).addValue("displayName", displayName));
        jdbc.update("INSERT INTO user_settings(user_id) VALUES (:id)", new MapSqlParameterSource("id", id));
        return new PulseGridPrincipal(id, displayName, normalized, passwordHash, null);
    }

    public Optional<PulseGridPrincipal> findByOAuth(String provider, String subject) {
        return jdbc.query("""
                SELECT u.id,u.display_name,u.email,u.password_hash,u.avatar_url FROM oauth_accounts o
                JOIN users u ON u.id=o.user_id WHERE o.provider=:provider AND o.provider_subject=:subject
                """,new MapSqlParameterSource().addValue("provider",provider).addValue("subject",subject),(rs,row)->new PulseGridPrincipal(
                rs.getObject("id",UUID.class),rs.getString("display_name"),rs.getString("email"),rs.getString("password_hash"),rs.getString("avatar_url"))).stream().findFirst();
    }

    public PulseGridPrincipal createOAuth(String displayName,String email,String avatarUrl) {
        UUID candidateId = UUID.randomUUID();
        String normalized = normalize(email);
        PulseGridPrincipal user = jdbc.query("""
                INSERT INTO users(id, username, email, password_hash, display_name, avatar_url)
                VALUES (:id, :username, :email, null, :name, :avatar)
                ON CONFLICT (lower(email)) DO UPDATE SET email = excluded.email
                RETURNING id, display_name, email, password_hash, avatar_url
                """, new MapSqlParameterSource()
                .addValue("id", candidateId)
                .addValue("username", "oauth-" + candidateId)
                .addValue("email", normalized)
                .addValue("name", displayName)
                .addValue("avatar", avatarUrl), (rs, row) -> new PulseGridPrincipal(
                rs.getObject("id", UUID.class), rs.getString("display_name"), rs.getString("email"),
                rs.getString("password_hash"), rs.getString("avatar_url"))).getFirst();
        jdbc.update("INSERT INTO user_settings(user_id) VALUES (:id) ON CONFLICT (user_id) DO NOTHING",
                new MapSqlParameterSource("id", user.userId()));
        return user;
    }

    public void linkOAuth(UUID userId,String provider,String subject,String email) {
        jdbc.update("""
                INSERT INTO oauth_accounts(id,user_id,provider,provider_subject,provider_email)
                VALUES (:id,:userId,:provider,:subject,:email)
                ON CONFLICT (provider, provider_subject) DO NOTHING
                """,
                new MapSqlParameterSource().addValue("id",UUID.randomUUID()).addValue("userId",userId).addValue("provider",provider).addValue("subject",subject).addValue("email",normalize(email)));
    }

    public PulseGridPrincipal updateProfile(UUID id, String displayName, String avatarUrl) {
        jdbc.update("UPDATE users SET display_name=:name, avatar_url=:avatar, updated_at=now() WHERE id=:id",
                new MapSqlParameterSource().addValue("id", id).addValue("name", displayName).addValue("avatar", avatarUrl));
        return findById(id);
    }

    public static String normalize(String email) { return email == null ? "" : email.trim().toLowerCase(Locale.ROOT); }
}
