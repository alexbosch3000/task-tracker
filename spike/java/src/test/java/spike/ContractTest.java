package spike;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.mockmvc.MockMvcRequest;
import com.atlassian.oai.validator.mockmvc.MockMvcResponse;
import com.atlassian.oai.validator.model.Request.Method;
import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.model.SimpleResponse;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

/** The hand-written types and the running application, against the contract read from `api/`. */
@SpringBootTest
@AutoConfigureMockMvc
class ContractTest {
    static final OpenApiInteractionValidator CONTRACT = Contract.load("openapi.yaml");
    static final List<String> VALID = Samples.VALID;

    @Autowired MockMvc mvc;
    @Autowired JsonMapper mapper;
    @MockitoBean SpikeApplication.CommandHandler handler;

    static List<String> check(String body) {
        return Contract.errors(CONTRACT.validateRequest(SimpleRequest.Builder.post("/v1/commands").withContentType("application/json")
                .withAuthorization("Bearer x").withBody(body).build()));
    }

    static CommandResponse response(CommandResponse.Outcome outcome) {
        UUID task = UUID.fromString("0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c2001");
        return new CommandResponse(List.of(new CommandResponse.Result(UUID.randomUUID(), outcome, task)),
                new CommandResponse.State(OffsetDateTime.parse("2026-12-30T09:41:00.123+01:00"),
                        List.of(new CommandResponse.Task(task, "Incident", null, "running", List.of(), 0, 0)),
                        List.of(), List.of(), List.of(), 0));
    }

    MvcResult send(String body) throws Exception {
        return mvc.perform(post("/v1/commands").header("Authorization", "Bearer x").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn();
    }

    @Test
    void theSamplesCoverTheTenTypes() {
        assertThat(Command.class.getPermittedSubclasses()).hasSize(10);
        assertThat(VALID.stream().map(json -> mapper.readValue(json, Command.class).getClass()))
                .containsExactlyInAnyOrder(Arrays.stream(Command.class.getPermittedSubclasses()).toArray(Class[]::new));
    }

    @ParameterizedTest
    @FieldSource("VALID")
    void aCommandIsReadAndWrittenBackUnchanged(String json) {
        String written = mapper.writeValueAsString(mapper.readValue(json, Command.class));
        assertThat(mapper.readTree(written)).isEqualTo(mapper.readTree(json));
        assertThat(check(Samples.batch(written))).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("spike.Samples#invalid")
    void theContractAndTheApplicationRefuseTheSameCommands(List<String> invalid) throws Exception {
        assertThat(check(invalid.get(1))).as("contract").isNotEmpty();
        MvcResult result = send(invalid.get(1));
        assertThat(result.getResponse().getStatus()).as("application").isEqualTo(400);
        assertThat(Contract.errors(CONTRACT.validateResponse("/v1/commands", Method.POST, MockMvcResponse.of(result.getResponse())))).isEmpty();
    }

    /** A command that the contract allows must never be refused: the user would lose it. */
    @ParameterizedTest
    @MethodSource("spike.Samples#limits")
    void theContractAndTheApplicationAcceptTheSameLimits(List<String> valid) throws Exception {
        given(handler.handle(any())).willReturn(response(CommandResponse.Outcome.APPLIED));
        assertThat(check(valid.get(1))).as("contract").isEmpty();
        assertThat(send(valid.get(1)).getResponse().getStatus()).as("application").isEqualTo(200);
    }

    @Test
    void theAnswerOfTheApplicationFollowsTheContract() throws Exception {
        given(handler.handle(any())).willReturn(response(CommandResponse.Outcome.APPLIED));
        MvcResult result = send(Samples.batch(VALID.toArray(String[]::new)));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(Contract.errors(CONTRACT.validate(MockMvcRequest.of(result.getRequest()), MockMvcResponse.of(result.getResponse())))).isEmpty();
    }

    /** `GET /commands` gives commands back: the union is checked in the answers too. */
    @ParameterizedTest
    @CsvSource({"pause-task, true", "delete-task, false"})
    void aCommandInAnAnswerIsChecked(String type, boolean valid) {
        String body = "{\"items\": [{\"reason\": \"unknown-task\", \"receivedAt\": \"2026-12-30T09:41:00.123+01:00\", \"command\": "
                + Samples.command(type, "") + "}]}";
        List<String> errors = Contract.errors(CONTRACT.validateResponse("/v1/commands", Method.GET,
                SimpleResponse.Builder.ok().withContentType("application/json").withBody(body).build()));
        assertThat(errors.isEmpty()).as(errors.toString()).isEqualTo(valid);
    }

    @Test
    void aWrongAnswerOfTheApplicationIsDetected() throws Exception {
        given(handler.handle(any())).willReturn(response(null));
        MvcResult result = send(Samples.batch(VALID.getFirst()));
        assertThat(Contract.errors(CONTRACT.validateResponse("/v1/commands", Method.POST, MockMvcResponse.of(result.getResponse()))))
                .singleElement().asString().contains("outcome");
    }

    @Test
    void anAbsentFieldIsNotANullField() {
        var update = (Command.UpdateTask) mapper.readValue(Samples.command("update-task", "\"key\": null"), Command.class);
        assertThat(update.key().isPresent()).isTrue();
        assertThat(update.key().get()).isNull();
        assertThat(update.note().isPresent()).isFalse();
        assertThat(update.labels().isPresent()).as("absent, not empty: an empty list removes every label").isFalse();
    }

    /** LIMITS: the application reads these three as "absent", the contract refuses them. */
    @ParameterizedTest
    @ValueSource(strings = {"\"plannedEnd\": \"\"", "\"url\": \"\"", "\"effectiveAt\": null"})
    void whatTheApplicationAcceptsBeyondTheContract(String fields) throws Exception {
        String body = Samples.batch(Samples.command("update-task", fields));
        assertThat(check(body)).isNotEmpty();
        assertThat(send(body).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void theOffsetOfTheDeviceIsKept() {
        Command command = mapper.readValue(Samples.command("pause-task", ""), Command.class);
        assertThat(command.occurredAt()).hasToString("2026-12-30T09:40:00.123+01:00");
    }

    /** Exhaustive without a default: a type that is added or removed stops the build here. */
    static String handle(Command command) {
        return switch (command) {
            case Command.CreateTask c -> c.text();
            case Command.StartTask c -> c.otherRunningTasks().name();
            case Command.PauseTask c -> "pause";
            case Command.FinishTask c -> "finish";
            case Command.CancelTask c -> "cancel";
            case Command.ReopenTask c -> "reopen";
            case Command.UpdateTask c -> "update";
            case Command.AddSession c -> "add " + c.sessionId();
            case Command.UpdateSession c -> "update " + c.sessionId();
            case Command.RemoveSession c -> "remove " + c.sessionId();
        };
    }

    @Test
    void theSwitchHandlesEveryType() {
        assertThat(VALID.stream().map(json -> handle(mapper.readValue(json, Command.class)))).hasSize(10).doesNotContainNull();
    }
}
