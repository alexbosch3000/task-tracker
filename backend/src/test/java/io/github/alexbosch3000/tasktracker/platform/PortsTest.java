package io.github.alexbosch3000.tasktracker.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.alexbosch3000.tasktracker.Instance;
import io.github.alexbosch3000.tasktracker.IntegrationTest;
import io.github.alexbosch3000.tasktracker.TestDatabase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PortsTest extends IntegrationTest {

    /** What a client can write to pass for a request that a reverse proxy received on the admin port. */
    private static final String[] FORGED = {
        "X-Forwarded-Port", "8081", "X-Forwarded-Host", "localhost:8081", "X-Forwarded-Proto", "https",
        "X-Forwarded-For", "127.0.0.1", "X-Forwarded-Prefix", "/healthz",
        "Forwarded", "for=127.0.0.1;host=localhost:8081;proto=https"};

    @ParameterizedTest
    @CsvSource({
        "/healthz,                          200, 401",
        "/readyz,                           200, 401",
        "/actuator/health/liveness,         401, 200",
        "/actuator/health/readiness,        401, 200",
        "/actuator/prometheus,              401, 200",
        "/actuator/info,                    401, 200",
        "/actuator,                         401, 401",
        "/actuator/env,                     401, 401",
        "/v1/state,                         401, 401",
        "/admin/v1/instance,                401, 401",
        "/unknown,                          401, 401",
        "/error,                            401, 401",
        // Refused by the firewall of Spring Security, before any path is compared.
        "/v1/../actuator/prometheus,        400, 400",
        "/healthz/..;/actuator/prometheus,  400, 400"})
    void aPathAnswersOnItsOwnPortOnly(String path, int main, int admin) {
        assertThat(instance.main("GET", path).statusCode()).as("main port").isEqualTo(main);
        assertThat(instance.admin("GET", path).statusCode()).as("admin port").isEqualTo(admin);
        assertThat(instance.main("GET", path, FORGED).statusCode()).as("main port, forged").isEqualTo(main);
        assertThat(instance.admin("GET", path, FORGED).statusCode()).as("admin port, forged").isEqualTo(admin);
    }

    /** On Kubernetes, Spring Boot trusts these headers unless it is told not to. */
    @Test
    void forwardedHeadersAreNotReadOnAnyPlatform() {
        try (var context = Instance.start(TestDatabase.settings(TestDatabase.shared()),
                "--spring.main.cloud-platform=kubernetes")) {
            // Spring Security sends this header when it believes that the request came over HTTPS.
            assertThat(new Instance(context).main("GET", "/healthz", FORGED).headers()
                    .firstValue("Strict-Transport-Security")).isEmpty();
        }
    }
}
