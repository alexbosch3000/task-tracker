package io.github.alexbosch3000.tasktracker.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.alexbosch3000.tasktracker.Instance;
import io.github.alexbosch3000.tasktracker.TestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Going back to the previous image must not need a restore: each migration works with the previous version of the
 * code.
 */
class RollbackTest {

    @Test
    void startsOnADatabaseThatANewerVersionMigrated() {
        try (var database = TestDatabase.create()) {
            database.start();
            var settings = TestDatabase.settings(database);
            try (var newer = Instance.start(settings)) {
                newer.getBean(JdbcClient.class).sql("""
                        INSERT INTO flyway_schema_history
                            (installed_rank, version, description, type, script, installed_by, execution_time, success)
                        VALUES (1000, '1000', 'later', 'SQL', 'V1000__later.sql', current_user, 1, true)""").update();
            }
            try (var older = Instance.start(settings)) {
                assertThat(new Instance(older).main("GET", "/readyz").statusCode()).isEqualTo(200);
            }
        }
    }
}
