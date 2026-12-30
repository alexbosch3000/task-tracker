package io.github.alexbosch3000.tasktracker.contract;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request.Method;
import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.report.ValidationReport.Level;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;

/** One contract of `api/`: the source of truth, that the application follows (decision 31). */
enum Contract {

    MAIN("openapi.yaml", "/v1"),
    ADMIN("openapi-admin.yaml", "/admin/v1");

    final String base;
    private final Map<String, Object> document;
    private final OpenApiInteractionValidator validator;

    Contract(String file, String base) {
        Path path = Path.of("../api", file);
        this.base = base;
        this.validator = OpenApiInteractionValidator.createForSpecificationUrl(path.toString())
                .withLevelResolver(LevelResolver.create()
                        // Added by the validator to each part of an `allOf`: every command would be refused.
                        .withLevel("validation.schema.additionalProperties", Level.IGNORE)
                        // Defect of version 3.0.0, which never finds the type. `oneOf` and `const` still check it.
                        .withLevel("validation.request.body.schema.discriminator.oneOf.no_match_found", Level.IGNORE)
                        .withLevel("validation.response.body.schema.discriminator.oneOf.no_match_found", Level.IGNORE)
                        .build())
                .build();
        try (var reader = Files.newBufferedReader(path)) {
            this.document = new Yaml().load(reader);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    Map<String, Map<String, Object>> paths() {
        return (Map<String, Map<String, Object>>) document.get("paths");
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> schemas() {
        return (Map<String, Object>) ((Map<String, Object>) document.get("components")).get("schemas");
    }

    /** What the contract refuses in a request that has a token. Empty: it is valid. */
    List<String> errorsOfRequest(Method method, String path, String body) {
        return errors(validator.validateRequest(new SimpleRequest.Builder(method, path)
                .withContentType("application/json").withAuthorization("Bearer x").withBody(body).build()));
    }

    List<String> errorsOfResponse(Method method, String path, HttpResponse<String> response) {
        return errors(validator.validateResponse(path, method, SimpleResponse.Builder.status(response.statusCode())
                .withContentType(response.headers().firstValue("Content-Type").orElse(null))
                .withBody(response.body()).build()));
    }

    private static List<String> errors(ValidationReport report) {
        return report.getMessages().stream().filter(message -> message.getLevel() != Level.IGNORE)
                .map(message -> message.getKey() + ": " + message.getMessage()).toList();
    }
}
