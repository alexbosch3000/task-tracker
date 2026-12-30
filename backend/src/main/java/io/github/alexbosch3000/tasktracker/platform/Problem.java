package io.github.alexbosch3000.tasktracker.platform;

import jakarta.validation.constraints.NotNull;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Error answer of both contracts (RFC 9457). Not the `ProblemDetail` of Spring: it leaves `type` out when it is
 * empty, although the contract requires it, and adds `instance`, which the contract does not have.
 */
public record Problem(@NotNull URI type, @NotNull String title, @NotNull Integer status, String detail,
                      String traceId) {

    private static final URI NO_TYPE = URI.create("about:blank");

    static ResponseEntity<Object> answer(HttpStatusCode status, String detail) {
        HttpStatus known = HttpStatus.resolve(status.value());
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new Problem(NO_TYPE, known == null ? "Error" : known.getReasonPhrase(), status.value(), detail,
                        TraceId.current()));
    }
}
