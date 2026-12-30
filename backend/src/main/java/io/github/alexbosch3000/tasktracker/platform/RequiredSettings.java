package io.github.alexbosch3000.tasktracker.platform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

/**
 * Checks the settings without which an instance cannot run, before any bean is created: the operator reads every
 * missing name at once. Only names are given in the messages, never a value nor a path.
 */
class RequiredSettings implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    /** In the order of api/openapi-admin.yaml, which defines them. */
    static final List<String> NAMES = List.of("DATABASE_URL", "DATABASE_USER", "DATABASE_PASSWORD", "MASTER_KEY",
            "OIDC_ISSUER", "OIDC_CLIENT_ID", "ADMIN_SUBJECTS");

    /** These can come from a file named by NAME_FILE, such as a Docker secret. The file wins. */
    static final Set<String> SECRETS = Set.of("DATABASE_PASSWORD", "MASTER_KEY");

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        check(context.getEnvironment());
    }

    static void check(ConfigurableEnvironment environment) {
        List<String> problems = new ArrayList<>();
        Map<String, Object> read = new HashMap<>();
        for (String name : NAMES) {
            String file = SECRETS.contains(name) ? environment.getProperty(name + "_FILE") : null;
            if (StringUtils.hasText(file)) {
                readSecret(name, file, read, problems);
            } else if (!StringUtils.hasText(environment.getProperty(name))) {
                problems.add(name + (SECRETS.contains(name) ? " is not set, and neither is " + name + "_FILE"
                        : " is not set"));
            }
        }
        if (!problems.isEmpty()) {
            throw new MissingSettingsException(problems);
        }
        environment.getPropertySources().addFirst(new MapPropertySource("secretFiles", read));
    }

    private static void readSecret(String name, String file, Map<String, Object> read, List<String> problems) {
        try {
            String value = Files.readString(Path.of(file)).strip();
            if (value.isEmpty()) {
                problems.add(name + ": the file named by " + name + "_FILE is empty");
            }
            read.put(name, value);
        } catch (IOException | InvalidPathException e) {
            problems.add(name + ": the file named by " + name + "_FILE cannot be read ("
                    + e.getClass().getSimpleName() + ")");
        }
    }
}
