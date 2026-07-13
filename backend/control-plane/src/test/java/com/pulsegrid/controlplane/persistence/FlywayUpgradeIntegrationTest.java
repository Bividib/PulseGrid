package com.pulsegrid.controlplane.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class FlywayUpgradeIntegrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:16-alpine");

    @Test void migratesV2SeededDatabaseThroughAuthSessionsAndDeadlines(){
        Flyway v2=flyway("2");v2.clean();v2.migrate();
        JdbcTemplate jdbc=jdbc();assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Integer.class)).isEqualTo(1);
        Flyway latest=flyway(null);latest.migrate();
        assertThat(jdbc.queryForObject("SELECT display_name FROM users WHERE email='local@pulsegrid.dev'",String.class)).isEqualTo("local-user");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name IN ('spring_session','spring_session_attributes','oauth_accounts','user_settings')",Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT character_maximum_length FROM information_schema.columns WHERE table_name='spring_session' AND column_name='principal_name'",Integer.class)).isEqualTo(254);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name='job_submissions' AND column_name='deadline_at'",Integer.class)).isEqualTo(1);
        assertThatThrownBy(()->jdbc.update("INSERT INTO users(id,username,email,password_hash,display_name) VALUES (gen_random_uuid(),'duplicate','LOCAL@PULSEGRID.DEV',null,'Duplicate')")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    private Flyway flyway(String target){var config=Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()).locations("classpath:db/migration").cleanDisabled(false);if(target!=null)config.target(target);return config.load();}
    private JdbcTemplate jdbc(){return new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()));}
}
