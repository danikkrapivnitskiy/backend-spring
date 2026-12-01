package com.example.tasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.tasks.support.AbstractIntegrationTest;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

// Runs against a fresh container database, so V1 is applied to an empty schema
class FlywayMigrationTest extends AbstractIntegrationTest {

    @Autowired Flyway flyway;

    @Autowired JdbcTemplate jdbc;

    @Test
    void migratesCleanDatabaseAndSeedsCategories() {
        assertThat(flyway.info().applied())
                .anySatisfy(migration -> {
                    assertThat(migration.getVersion().getVersion()).isEqualTo("1");
                    assertThat(migration.getState()).isEqualTo(MigrationState.SUCCESS);
                });

        List<String> names =
                jdbc.queryForList("SELECT name FROM category ORDER BY id", String.class);
        assertThat(names).containsExactly("Work", "Personal", "Study", "Health", "Finance");
    }

    @Test
    void statusCheckConstraintRejectsUnknownStatus() {
        String userId = "flyway-" + UUID.randomUUID();
        jdbc.update(
                "INSERT INTO app_user (id, display_name, created_at, updated_at) VALUES (?, 'U', now(), now())",
                userId);
        try {
            assertThatThrownBy(() ->
                            jdbc.update(
                                    """
                                    INSERT INTO task (id, owner_id, title, status, version, created_at, updated_at)
                                    VALUES (gen_random_uuid(), ?, 't', 'BOGUS', 0, now(), now())\
                                    """,
                                    userId))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.update("DELETE FROM app_user WHERE id = ?", userId);
        }
    }
}
