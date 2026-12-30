package io.github.alexbosch3000.tasktracker.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.atlassian.oai.validator.model.Request.Method;
import io.github.alexbosch3000.tasktracker.IntegrationTest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Every operation of both contracts, written or not yet: without a token, it is refused as the contract says. */
class DenyByDefaultTest extends IntegrationTest {

    private static final Set<String> METHODS = Set.of("get", "put", "post", "delete", "patch");

    record Operation(Contract contract, Method method, String path) {
    }

    static List<Operation> operations() {
        return Stream.of(Contract.values()).flatMap(contract -> contract.paths().entrySet().stream()
                .flatMap(path -> path.getValue().entrySet().stream()
                        .filter(operation -> METHODS.contains(operation.getKey()))
                        // `security: []`: the return address of the sign-in to a tool (lot 2) has no token.
                        .filter(operation -> !List.of().equals(((Map<?, ?>) operation.getValue()).get("security")))
                        .map(operation -> new Operation(contract, Method.valueOf(operation.getKey().toUpperCase()),
                                contract.base + path.getKey().replaceAll("\\{\\w+}",
                                        "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c0001"))))).toList();
    }

    @ParameterizedTest
    @MethodSource("operations")
    void anOperationWithoutATokenIsRefused(Operation operation) {
        String method = operation.method().name();
        List<HttpResponse<String>> responses = List.of(instance.main(method, operation.path()),
                instance.admin(method, operation.path()));
        assertThat(responses).allSatisfy(response -> {
            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(operation.contract().errorsOfResponse(operation.method(), operation.path(), response)).isEmpty();
        });
    }

    @Test
    void theContractsAreReadInFull() {
        assertThat(operations()).hasSizeGreaterThan(30).extracting(Operation::contract)
                .contains(Contract.MAIN, Contract.ADMIN);
    }

    /** The check above proves something only if a wrong answer is found. */
    @Test
    void anAnswerThatBreaksTheContractIsDetected() {
        assertThat(Contract.MAIN.errorsOfResponse(Method.GET, "/v1/state", instance.main("GET", "/healthz")))
                .isNotEmpty();
    }
}
