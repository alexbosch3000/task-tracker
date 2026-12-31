package io.github.alexbosch3000.tasktracker.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.atlassian.oai.validator.model.Request.Method;
import io.github.alexbosch3000.tasktracker.IntegrationTest;
import io.github.alexbosch3000.tasktracker.command.Command;
import io.github.alexbosch3000.tasktracker.command.CommandBatch;
import jakarta.validation.Validator;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** The types and the JSON settings of the application, against the contract. The endpoint comes in step 1.4. */
class CommandJsonTest extends IntegrationTest {

    static final List<String> VALID = Samples.VALID;

    @Autowired
    JsonMapper mapper;
    @Autowired
    Validator validator;

    private static List<String> refusedByTheContract(String body) {
        return Contract.MAIN.errorsOfRequest(Method.POST, "/v1/commands", body);
    }

    /** As Spring does for a `@Valid @RequestBody`. */
    private boolean acceptedByTheApplication(String body) {
        try {
            return validator.validate(mapper.readValue(body, CommandBatch.class)).isEmpty();
        } catch (JacksonException e) {
            return false;
        }
    }

    @Test
    void theSamplesCoverEveryType() {
        assertThat(VALID.stream().map(json -> mapper.readValue(json, Command.class).getClass()))
                .containsExactlyInAnyOrder(
                        Arrays.stream(Command.class.getPermittedSubclasses()).toArray(Class[]::new));
    }

    /** Absent fields stay absent, instants keep their offset and their milliseconds. */
    @ParameterizedTest
    @FieldSource("VALID")
    void aCommandIsReadAndWrittenBackUnchanged(String json) {
        String written = mapper.writeValueAsString(mapper.readValue(json, Command.class));
        assertThat(mapper.readTree(written)).isEqualTo(mapper.readTree(json));
        assertThat(refusedByTheContract(Samples.batch(written))).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("io.github.alexbosch3000.tasktracker.contract.Samples#invalid")
    void theContractAndTheApplicationRefuseTheSameCommands(List<String> invalid) {
        assertThat(refusedByTheContract(invalid.get(1))).as("contract").isNotEmpty();
        assertThat(acceptedByTheApplication(invalid.get(1))).as("application").isFalse();
    }

    /** A command that the contract allows must never be refused: the user would lose it. */
    @ParameterizedTest
    @MethodSource("io.github.alexbosch3000.tasktracker.contract.Samples#limits")
    void theContractAndTheApplicationAcceptTheSameLimits(List<String> valid) {
        assertThat(refusedByTheContract(valid.get(1))).as("contract").isEmpty();
        assertThat(acceptedByTheApplication(valid.get(1))).as("application").isTrue();
    }

    /** Known limit of decision 31: the application reads these three as "absent", the contract refuses them. */
    @ParameterizedTest
    @ValueSource(strings = {"\"plannedEnd\": \"\"", "\"url\": \"\"", "\"effectiveAt\": null"})
    void whatTheApplicationAcceptsBeyondTheContract(String fields) {
        String body = Samples.batch(Samples.command("update-task", fields));
        assertThat(refusedByTheContract(body)).isNotEmpty();
        assertThat(acceptedByTheApplication(body)).isTrue();
    }

    @Test
    void anAbsentFieldIsNotAnErasedField() {
        String json = Samples.command("update-task", "\"key\": null");
        var update = (Command.UpdateTask) mapper.readValue(json, Command.class);
        assertThat(update.key().isPresent()).isTrue();
        assertThat(update.key().get()).isNull();
        assertThat(update.note().isPresent()).isFalse();
        assertThat(update.labels().isPresent()).as("an empty list would remove every label").isFalse();
    }

    @Test
    void theOffsetOfTheDeviceIsKept() {
        Command command = mapper.readValue(Samples.command("pause-task", ""), Command.class);
        assertThat(command.occurredAt()).hasToString("2026-12-30T09:40:00.123+01:00");
    }
}
