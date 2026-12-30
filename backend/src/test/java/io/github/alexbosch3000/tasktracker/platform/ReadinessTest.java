package io.github.alexbosch3000.tasktracker.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.github.dockerjava.api.DockerClient;
import io.github.alexbosch3000.tasktracker.Instance;
import io.github.alexbosch3000.tasktracker.TestDatabase;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Its own PostgreSQL, since the tests stop it. */
class ReadinessTest {

    static final PostgreSQLContainer DATABASE = TestDatabase.create();
    static DockerClient docker;

    @BeforeAll
    static void start() throws IOException {
        // Docker gives another random port after a restart: the port has to be chosen here.
        try (ServerSocket free = new ServerSocket(0)) {
            DATABASE.setPortBindings(List.of("127.0.0.1:" + free.getLocalPort() + ":5432"));
        }
        DATABASE.start();
        docker = DATABASE.getDockerClient();
    }

    @AfterAll
    static void stop() {
        DATABASE.stop();
    }

    static void expect(Instance instance, int readiness) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(
                () -> assertThat(instance.main("GET", "/readyz").statusCode()).isEqualTo(readiness));
        assertThat(instance.main("GET", "/healthz").statusCode()).as("the process itself is healthy").isEqualTo(200);
        assertThat(instance.admin("GET", "/actuator/health/readiness").statusCode()).isEqualTo(readiness);
    }

    /** "Done when" of step 0.3. */
    @Test
    void readinessFollowsTheDatabaseWithoutARestart() {
        try (ConfigurableApplicationContext application = Instance.start(TestDatabase.settings(DATABASE))) {
            Instance instance = new Instance(application);
            expect(instance, 200);

            docker.stopContainerCmd(DATABASE.getContainerId()).withTimeout(5).exec();
            expect(instance, 503);
            docker.startContainerCmd(DATABASE.getContainerId()).exec();
            expect(instance, 200);

            // Frozen: the connections stay open and nothing answers. Without a time limit, /readyz would wait forever.
            docker.pauseContainerCmd(DATABASE.getContainerId()).exec();
            try {
                expect(instance, 503);
            } finally {
                docker.unpauseContainerCmd(DATABASE.getContainerId()).exec();
            }
            expect(instance, 200);
        }
    }

    @Test
    void theApplicationWaitsForADatabaseThatStartsLater() throws Exception {
        docker.stopContainerCmd(DATABASE.getContainerId()).withTimeout(5).exec();
        Map<String, String> settings = TestDatabase.settings(DATABASE);
        var starting = CompletableFuture.supplyAsync(() -> Instance.start(settings));
        Thread.sleep(2000);
        assertThat(starting).as("still waiting").isNotDone();
        docker.startContainerCmd(DATABASE.getContainerId()).exec();
        try (ConfigurableApplicationContext application = starting.join()) {
            expect(new Instance(application), 200);
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void aWrongPasswordStopsTheStartWithAReadableMessage(CapturedOutput output) {
        var settings = TestDatabase.settings(DATABASE.getJdbcUrl(), DATABASE.getUsername(), "invented-1");
        assertThatThrownBy(() -> Instance.start(settings, "--spring.flyway.connect-retries=0"));
        assertThat(output).contains("The database cannot be used", "password authentication failed")
                .doesNotContain("invented-1", "\\tat ");
    }
}
