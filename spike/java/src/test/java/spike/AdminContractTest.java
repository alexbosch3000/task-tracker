package spike;

import static org.assertj.core.api.Assertions.assertThat;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.SimpleRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** `if/then`, `propertyNames`, and a reference from one contract file to the other. */
class AdminContractTest {
    static final OpenApiInteractionValidator CONTRACT = Contract.load("openapi-admin.yaml");

    static boolean accepts(SimpleRequest.Builder request, String body) {
        return !CONTRACT.validateRequest(request.withContentType("application/json").withAuthorization("Bearer x").withBody(body).build()).hasErrors();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            {"enabled": false}                    | todo | true
            {"enabled": true, "clientId": "a"}    | todo | true
            {"enabled": true}                     | todo | false
            {"enabled": false, "other": 1}        | todo | false
            {"enabled": false}                    | To_Do | false
            """)
    void configuration(String provider, String name, boolean accepted) {
        String body = "{\"name\": \"personal\", \"providers\": {\"" + name + "\": " + provider + "}}";
        assertThat(accepts(SimpleRequest.Builder.put("/admin/v1/configuration"), body)).isEqualTo(accepted);
    }

    @ParameterizedTest
    @CsvSource({"running, true", "sleeping, false"})
    void importOfAnExportOfTheMainContract(String workState, boolean accepted) {
        String body = """
                {"exportedAt": "2026-12-30T09:41:00.000+01:00", "labels": [], "tasks": [
                  {"id": "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c2001", "title": "Incident", "workState": "%s", "labels": [],
                   "closedWorkSeconds": 0, "interruptions": 0, "sessions": []}]}""".formatted(workState);
        assertThat(accepts(SimpleRequest.Builder.post("/admin/v1/imports")
                .withQueryParam("userId", "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c5001"), body)).isEqualTo(accepted);
    }
}
