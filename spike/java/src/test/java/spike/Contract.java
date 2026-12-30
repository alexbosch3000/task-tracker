package spike;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.report.ValidationReport.Level;
import java.util.List;

/** Reads a contract from `api/`. Two checks that the validator adds to the contract are off: both refuse valid commands. */
final class Contract {
    static OpenApiInteractionValidator load(String file) {
        return OpenApiInteractionValidator.createForSpecificationUrl(System.getProperty("contracts") + "/" + file)
                .withLevelResolver(LevelResolver.create()
                        // It adds `additionalProperties: false` to each part of an `allOf`. The ones written in the contract still apply.
                        .withLevel("validation.schema.additionalProperties", Level.IGNORE)
                        // Its reading of `discriminator` never finds the type. `oneOf` and `const` already check it.
                        .withLevel("validation.request.body.schema.discriminator.oneOf.no_match_found", Level.IGNORE)
                        .withLevel("validation.response.body.schema.discriminator.oneOf.no_match_found", Level.IGNORE)
                        .build())
                .build();
    }

    static List<String> errors(ValidationReport report) {
        return report.getMessages().stream().filter(message -> message.getLevel() != Level.IGNORE)
                .map(message -> message.getKey() + ": " + message.getMessage()).toList();
    }

    private Contract() {}
}
