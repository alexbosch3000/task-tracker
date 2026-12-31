package io.github.alexbosch3000.tasktracker;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.yaml.snakeyaml.Yaml;

/** Throwaway PostgreSQL, and settings of an invented instance that uses it. */
public final class TestDatabase {

    private static PostgreSQLContainer shared;

    private TestDatabase() {
    }

    /** One server for all the tests that do not stop it. Testcontainers removes it at the end. */
    public static synchronized PostgreSQLContainer shared() {
        if (shared == null) {
            shared = create();
            shared.start();
        }
        return shared;
    }

    /** The image of docker-compose.yml, digest included: Dependabot has one place to update. */
    public static PostgreSQLContainer create() {
        try (var file = Files.newBufferedReader(Path.of("src/test/docker-compose.yml"))) {
            Map<String, Map<String, Map<String, String>>> compose = new Yaml().load(file);
            String image = compose.get("services").get("postgres").get("image");
            return new PostgreSQLContainer(DockerImageName.parse(image.replaceFirst(":[^@]+@", "@"))
                    .asCompatibleSubstituteFor("postgres"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Map<String, String> settings(String url, String user, String password) {
        return Map.of("DATABASE_URL", url, "DATABASE_USER", user, "DATABASE_PASSWORD", password,
                "MASTER_KEY", "invented-master-key", "OIDC_ISSUER", "https://login.example.org",
                "OIDC_CLIENT_ID", "invented-client", "ADMIN_SUBJECTS", "invented-subject");
    }

    public static Map<String, String> settings(PostgreSQLContainer database) {
        return settings(database.getJdbcUrl(), database.getUsername(), database.getPassword());
    }
}
