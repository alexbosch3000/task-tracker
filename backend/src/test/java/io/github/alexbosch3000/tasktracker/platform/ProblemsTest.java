package io.github.alexbosch3000.tasktracker.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.alexbosch3000.tasktracker.IntegrationTest;
import java.net.http.HttpResponse;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

class ProblemsTest extends IntegrationTest {

    @Autowired
    JsonMapper mapper;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    Problems.FromControllers controllers;

    private Problem read(HttpResponse<String> response) {
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        Problem problem = mapper.readValue(response.body(), Problem.class);
        assertThat(problem.status()).isEqualTo(response.statusCode());
        assertThat(problem.type()).hasToString("about:blank");
        assertThat(problem.traceId()).matches("[0-9a-f]{32}");
        return problem;
    }

    @Test
    void securitySpringAndTheServerAnswerInTheSameForm() {
        HttpResponse<String> refused = instance.main("GET", "/v1/state");
        assertThat(read(refused).title()).isEqualTo("Unauthorized");
        assertThat(refused.headers().firstValue("WWW-Authenticate")).hasValue("Bearer");

        HttpResponse<String> wrongMethod = instance.main("POST", "/healthz");
        assertThat(read(wrongMethod).title()).isEqualTo("Method Not Allowed");
        assertThat(wrongMethod.headers().firstValue("Allow")).isPresent();

        assertThat(read(instance.main("GET", "/v1//state")).title()).isEqualTo("Bad Request");
    }

    @Test
    void eachRequestHasItsOwnTraceId() {
        assertThat(read(instance.main("GET", "/v1/state")).traceId())
                .isNotEqualTo(read(instance.main("GET", "/v1/state")).traceId());
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void anUnexpectedErrorIsLoggedAndNotShown(CapturedOutput output) {
        var answer = controllers.unexpected(new IllegalStateException("internal reason"));
        assertThat(answer.getStatusCode().value()).isEqualTo(500);
        assertThat(mapper.writeValueAsString(answer.getBody())).doesNotContain("internal reason");
        assertThat(output).contains("internal reason");
    }

    /** Rule 6 of CLAUDE.md: PostgreSQL gives the whole refused row in the detail of its errors. */
    @Test
    void anErrorOfTheDatabaseDoesNotHoldTheTitleOfTheTask() {
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO task (id, user_id, title, status)
                VALUES (gen_random_uuid(), gen_random_uuid(), :title, 'wrong')""")
                .param("title", "Invented title").update())
                .hasMessageContaining("violates check constraint")
                .satisfies(error -> assertThat(error).hasStackTraceContaining("PSQLException"))
                .satisfies(error -> assertThat(Throwables.getStackTrace(error)).doesNotContain("Invented title"));
    }
}
