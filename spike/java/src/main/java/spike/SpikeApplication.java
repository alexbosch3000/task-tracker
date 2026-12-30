package spike;

import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.DateTimeFeature;

@SpringBootApplication
public class SpikeApplication {
    public static void main(String[] args) {
        SpringApplication.run(SpikeApplication.class, args);
    }

    @Bean
    JsonMapperBuilderCustomizer contractMapper() {
        return builder -> builder
                // The offset of `occurredAt` is the reference of a typed time.
                .disable(DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
                // "42" is not a number in the contract.
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                // 42.5 is not an integer: without this it becomes 42.
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    }

    /** The contract requires `type`. Spring leaves it out when it has nothing to say. */
    @RestControllerAdvice
    static class Problems extends ResponseEntityExceptionHandler {
        @Override
        protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
            if (body instanceof ProblemDetail problem && problem.getType() == null) {
                problem.setType(URI.create("about:blank"));
            }
            return super.createResponseEntity(body, headers, status, request);
        }
    }

    /** Replaced in the tests: the spike has no rule. */
    @FunctionalInterface
    interface CommandHandler {
        CommandResponse handle(CommandBatch batch);
    }

    @RestController
    static class CommandController {
        private final CommandHandler handler;

        CommandController(CommandHandler handler) {
            this.handler = handler;
        }

        @PostMapping("/v1/commands")
        CommandResponse send(@Valid @RequestBody CommandBatch batch) {
            return handler.handle(batch);
        }
    }
}
