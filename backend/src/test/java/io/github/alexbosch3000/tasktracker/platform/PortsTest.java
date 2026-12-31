package io.github.alexbosch3000.tasktracker.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.alexbosch3000.tasktracker.IntegrationTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PortsTest extends IntegrationTest {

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
    }
}
