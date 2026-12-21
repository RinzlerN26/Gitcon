package com.connector.gitcon;

import com.connector.gitcon.support.TestPostgres;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationTest {

    @Test
    void emptyDatabaseGetsEveryMigration() throws SQLException {
        String url = TestPostgres.createDatabase("migration_empty");

        try (ConfigurableApplicationContext app = startApp(url)) {
            assertThat(migrationTypes(app)).startsWith("1:SQL,2:SQL");
        }
    }

    @Test
    void databaseFromBeforeFlywayKeepsItsData() throws SQLException {
        String url = createDatabaseFromBeforeFlyway("migration_existing");
        TestPostgres.execute(url,
                "INSERT INTO users (username, password) VALUES ('old-user', 'hash')",
                """
                        INSERT INTO security_scans (scan_id, user_id, scan_type, owner, repository, commit_hash,
                                                    status, total_findings, started_at, created_at)
                        VALUES ('old-scan', 1, 'SECRETS', 'octo', 'demo', 'abcdef1', 'COMPLETED', 0, now(), now())
                        """);

        try (ConfigurableApplicationContext app = startApp(url)) {
            assertThat(migrationTypes(app)).startsWith("1:BASELINE,2:SQL");
            assertThat(app.getBean(JdbcTemplate.class).queryForObject(
                    "SELECT count(*) FROM security_scans WHERE scan_id = 'old-scan' AND skipped_files IS NULL",
                    Integer.class)).isEqualTo(1);
        }
    }

    @Test
    void appRefusesToStartWhenAColumnIsMissing() throws SQLException {
        String url = createDatabaseFromBeforeFlyway("migration_broken");
        TestPostgres.execute(url, "ALTER TABLE scan_findings DROP COLUMN line_context");

        assertThatThrownBy(() -> startApp(url).close())
                .hasStackTraceContaining("missing column [line_context]");
    }

    private String createDatabaseFromBeforeFlyway(String name) throws SQLException {
        String url = TestPostgres.createDatabase(name);

        Flyway.configure()
                .dataSource(url, TestPostgres.username(), TestPostgres.password())
                .target("1")
                .load()
                .migrate();
        TestPostgres.execute(url, "DROP TABLE flyway_schema_history");

        return url;
    }

    private ConfigurableApplicationContext startApp(String url) {
        return new SpringApplicationBuilder(GitconApplication.class)
                .profiles("test")
                .run("--server.port=0",
                        "--spring.datasource.url=" + url,
                        "--spring.datasource.username=" + TestPostgres.username(),
                        "--spring.datasource.password=" + TestPostgres.password());
    }

    private String migrationTypes(ConfigurableApplicationContext app) {
        return app.getBean(JdbcTemplate.class).queryForObject(
                "SELECT string_agg(version || ':' || type, ',' ORDER BY installed_rank) FROM flyway_schema_history",
                String.class);
    }
}