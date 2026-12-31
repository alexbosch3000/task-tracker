package io.github.alexbosch3000.tasktracker.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** docker-entrypoint.sh, with a false `java` that prints how it was called. */
class EntrypointTest {

    @TempDir
    Path folder;

    @BeforeEach
    void falseJava() throws IOException {
        Path java = Files.writeString(folder.resolve("java"), """
                #!/bin/sh
                echo "$@"
                echo "service=${OTEL_SERVICE_NAME:-} trace=${OTEL_INSTRUMENTATION_COMMON_LOGGING_TRACE_ID:-}"
                """);
        assertThat(java.toFile().setExecutable(true)).isTrue();
    }

    private String run(Map<String, String> environment) throws Exception {
        ProcessBuilder script = new ProcessBuilder("/bin/sh", "docker-entrypoint.sh").redirectErrorStream(true);
        script.environment().keySet().removeIf(name -> name.startsWith("OTEL_"));
        script.environment().put("PATH", folder + ":" + System.getenv("PATH"));
        script.environment().putAll(environment);
        Process process = script.start();
        String output = new String(process.getInputStream().readAllBytes());
        assertThat(process.waitFor()).as(output).isZero();
        return output;
    }

    @Test
    void withoutAnEndpointThereIsNoAgent() throws Exception {
        assertThat(run(Map.of())).startsWith("-XX:MaxRAMPercentage=50 -jar /app/task-tracker.jar")
                .contains("service= trace=\n");
        assertThat(run(Map.of("OTEL_EXPORTER_OTLP_ENDPOINT", ""))).doesNotContain("javaagent");
    }

    @Test
    void withAnEndpointTheAgentIsAttached() throws Exception {
        assertThat(run(Map.of("OTEL_EXPORTER_OTLP_ENDPOINT", "http://collector.example.org:4318")))
                .startsWith("-XX:MaxRAMPercentage=50 -javaagent:/otel/opentelemetry-javaagent.jar -jar /app/")
                .contains("service=task-tracker trace=trace.id");
    }
}
