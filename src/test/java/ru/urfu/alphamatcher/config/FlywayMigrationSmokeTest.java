package ru.urfu.alphamatcher.config;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Arrays;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Opt-in only: the caller must supply a fresh owned MySQL server, never a working database. */
@EnabledIfEnvironmentVariable(named = "ALPHA_MATCHER_MIGRATION_SMOKE_URL", matches = ".+")
class FlywayMigrationSmokeTest {
    private static final List<String> MIGRATIONS = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9");
    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing owned smoke setting: " + name);
        return value;
    }

    private ApplicationContextRunner application(String url) {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class))
                .withUserConfiguration(FlywayMigrationConfiguration.class)
                .withPropertyValues("spring.profiles.active=migration-smoke", "spring.datasource.url=" + url,
                        "spring.datasource.username=migration_smoke", "spring.datasource.password=" + env("ALPHA_MATCHER_MIGRATION_SMOKE_PASSWORD"),
                        "spring.datasource.hikari.maximum-pool-size=2");
    }

    @Test void freshMigrationValidationAndWrongCatalogLeaveOtherSchemasUntouched() throws Exception {
        String url = env("ALPHA_MATCHER_MIGRATION_SMOKE_URL");
        assertTrue(url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/alpha_matcher\\?.*"));
        try (Connection admin = DriverManager.getConnection(url, "migration_smoke_admin", env("ALPHA_MATCHER_MIGRATION_SMOKE_ROOT_PASSWORD"))) {
            try (var statement = admin.createStatement(); var row = statement.executeQuery("SELECT @@datadir,@@server_uuid")) {
                assertTrue(row.next());
                Path expected = Path.of(env("ALPHA_MATCHER_MIGRATION_SMOKE_DATADIR")).toRealPath();
                assertTrue(expected.getParent().getFileName().toString().startsWith("alpha-matcher-flyway-"));
                assertEquals(expected, Path.of(row.getString(1)).toRealPath());
                assertEquals(env("ALPHA_MATCHER_MIGRATION_SMOKE_UUID"), row.getString(2));
            }
            Set<String> schemasBefore = values(admin, "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA");
            assertFalse(schemasBefore.contains("alpha_matcher_dev"));
            assertEquals(Set.of(), tables(admin, "alpha_matcher"));
            assertEquals(Set.of("marker"), tables(admin, "unrelated_probe"));

            boolean clean="true".equals(System.getenv("ALPHA_MATCHER_MIGRATION_SMOKE_CLEAN"));
            int firstTarget=clean?9:8;
            application(url).withPropertyValues("spring.flyway.target="+firstTarget).run(context -> {
                assertNull(context.getStartupFailure());
                assertEquals(MIGRATIONS.subList(0,firstTarget),appliedVersions(context.getBean(Flyway.class)));
            });
            // Upgrade a real V8 preview row without rewriting its legacy evidence.
            String legacy="ENGINE:1.2.13-i3-evidence\nsynthetic legacy migration probe";
            try(var statement=admin.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO bulk_preview_job(id,initiator,from_date,to_date,include_processed,status,
                        inspected,selected_count,review_count) VALUES
                        ('migration-probe','a.rozhkov@bank.internal','2026-10-01','2026-10-31',TRUE,'READY',1,1,1)
                        """);
            }
            try(var insert=admin.prepareStatement("""
                    INSERT INTO bulk_preview_row(job_id,operation_id,operation_reference,source_version,decision_status,decision)
                    VALUES('migration-probe',1,'MIGRATION-PROBE',?,'REVIEW',?)
                    """)) {
                insert.setString(1,"0".repeat(64));insert.setString(2,legacy);assertEquals(1,insert.executeUpdate());
            }
            try(var statement=admin.createStatement()) {
                statement.executeUpdate("INSERT INTO bulk_execution(job_id,status,expected_revision,processed,packages) VALUES('migration-probe','COMPLETED',0,1,1)");
                statement.executeUpdate("INSERT INTO bulk_execution_result(job_id,operation_id,package_number,operation_reference,actor,outcome) VALUES('migration-probe',1,1,'MIGRATION-PROBE','a.rozhkov@bank.internal','SKIPPED')");
            }
            var historyBefore=values(admin,"SELECT CONCAT(job_id,':',operation_id,':',actor,':',outcome,':',recorded_at) FROM bulk_execution_result");
            application(url).run(context -> {
                assertNull(context.getStartupFailure());
                Flyway flyway = context.getBean(Flyway.class);
                assertTrue(flyway.validateWithResult().validationSuccessful);
                assertEquals(MIGRATIONS, appliedVersions(flyway));
            });
            assertEquals(Set.of(legacy),values(admin,"SELECT decision FROM bulk_preview_row WHERE job_id='migration-probe'"));
            assertEquals(historyBefore,values(admin,"SELECT CONCAT(job_id,':',operation_id,':',actor,':',outcome,':',recorded_at) FROM bulk_execution_result"));
            assertEquals(Set.of("0"),values(admin,"SELECT on_manual FROM bulk_preview_row WHERE job_id='migration-probe'"));
            assertEquals(Set.of("0:0"),values(admin,"SELECT CONCAT(manual_count,':',parameters_json IS NOT NULL) FROM bulk_preview_job WHERE id='migration-probe'"));
            assertEquals(Set.of(),values(admin,"SELECT job_id FROM bulk_manual_execution"));
            assertEquals(Set.of("client_type", "document_type", "legal_form", "contract_type", "contract_party_role",
                    "operation_party_role", "operation_status", "client", "contract", "contract_party", "operation",
                    "operation_party", "operation_contract_candidate", "flyway_schema_history",
                    "bulk_preview_job", "bulk_preview_row", "bulk_source_revision", "bulk_executor_permission",
                    "bulk_execution", "bulk_execution_result", "bulk_manual_execution", "registry_gram_state", "registry_gram"), tables(admin, "alpha_matcher"));
            assertEquals(schemasBefore, values(admin, "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA"));
            assertEquals(Set.of("keep"), values(admin, "SELECT value FROM unrelated_probe.marker"));
            assertEquals(Set.of("name:1", "contract_id:2"), values(admin, """
                    SELECT CONCAT(COLUMN_NAME,':',SEQ_IN_INDEX) FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA='alpha_matcher' AND TABLE_NAME='contract_party'
                    AND INDEX_NAME='ix_contract_party_name_contract'
                    """));
            assertEquals(Set.of("last_name:1", "first_name:2", "middle_name:3"), values(admin, """
                    SELECT CONCAT(COLUMN_NAME,':',SEQ_IN_INDEX) FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA='alpha_matcher' AND TABLE_NAME='client'
                    AND INDEX_NAME='ix_client_full_name'
                    """));
            assertEquals(Set.of("job_id:1", "operation_id:2", "decision_status:3"), values(admin, """
                    SELECT CONCAT(COLUMN_NAME,':',SEQ_IN_INDEX) FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA='alpha_matcher' AND TABLE_NAME='bulk_preview_row'
                    AND INDEX_NAME='ix_bulk_preview_paging'
                    """));

            try (var statement = admin.createStatement()) {
                statement.executeUpdate("INSERT INTO alpha_matcher.legal_form(code,name) VALUES ('KEEP','Existing row')");
            }
            application(url).run(context -> {
                assertNull(context.getStartupFailure());
                assertTrue(context.getBean(Flyway.class).validateWithResult().validationSuccessful);
                assertEquals(MIGRATIONS, appliedVersions(context.getBean(Flyway.class)));
            });
            assertEquals(Set.of("Existing row"), values(admin, "SELECT name FROM alpha_matcher.legal_form WHERE code='KEEP'"));

            // A deliberately mismatched test catalog, created only after ownership checks.
            try (var statement = admin.createStatement()) {
                statement.executeUpdate("CREATE DATABASE alpha_matcher_dev");
                statement.executeUpdate("GRANT SELECT ON alpha_matcher_dev.* TO 'migration_smoke'@'127.0.0.1'");
            }
            Set<String> schemasWithProbe = values(admin, "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA");
            application(url.replace("/alpha_matcher?", "/alpha_matcher_dev?")).run(context -> {
                Throwable failure = context.getStartupFailure();
                assertNotNull(failure);
                while (failure.getCause() != null) failure = failure.getCause();
                assertInstanceOf(IllegalStateException.class, failure);
                assertTrue(failure.getMessage().contains("Flyway requires the alpha_matcher catalog"));
            });
            assertEquals(Set.of(), tables(admin, "alpha_matcher_dev"));
            assertEquals(schemasWithProbe, values(admin, "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA"));
            assertEquals(Set.of("marker"), tables(admin, "unrelated_probe"));
            assertEquals(Set.of("keep"), values(admin, "SELECT value FROM unrelated_probe.marker"));
        }
    }

    private static List<String> appliedVersions(Flyway flyway) {
        return Arrays.stream(flyway.info().applied()).map(m -> m.getVersion().toString()).toList();
    }

    private static Set<String> tables(Connection connection, String schema) throws Exception {
        return values(connection, "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA='" + schema + "'");
    }

    private static Set<String> values(Connection connection, String sql) throws Exception {
        Set<String> values = new HashSet<>();
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            while (rows.next()) values.add(rows.getString(1));
        }
        return values;
    }
}
