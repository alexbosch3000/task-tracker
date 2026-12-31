package io.github.alexbosch3000.tasktracker.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.alexbosch3000.tasktracker.command.Command;
import io.github.alexbosch3000.tasktracker.command.CommandBatch;
import io.github.alexbosch3000.tasktracker.platform.Problem;
import jakarta.validation.constraints.NotNull;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/** A type written by hand misses a new optional field of the contract without a sound. This comparison finds it. */
class SchemaTest {

    record Fields(Set<String> all, Set<String> required) {
    }

    /** Fields of a schema, those of its `allOf` included. */
    @SuppressWarnings("unchecked")
    static Fields inContract(Contract contract, Map<String, Object> schema) {
        if (schema.get("$ref") instanceof String ref) {
            Object target = contract.schemas().get(ref.substring(ref.lastIndexOf('/') + 1));
            return inContract(contract, (Map<String, Object>) target);
        }
        Fields fields = new Fields(
                new TreeSet<>(((Map<String, Object>) schema.getOrDefault("properties", Map.of())).keySet()),
                new TreeSet<>((List<String>) schema.getOrDefault("required", List.of())));
        for (var part : (List<Map<String, Object>>) schema.getOrDefault("allOf", List.of())) {
            fields.all().addAll(inContract(contract, part).all());
            fields.required().addAll(inContract(contract, part).required());
        }
        return fields;
    }

    static Fields inContract(Contract contract, Class<?> type) {
        return inContract(contract, Map.of("$ref", type.getSimpleName()));
    }

    static Fields inJava(Class<?> type) {
        Fields fields = new Fields(new TreeSet<>(), new TreeSet<>());
        for (RecordComponent component : type.getRecordComponents()) {
            fields.all().add(component.getName());
            if (component.getAccessor().isAnnotationPresent(NotNull.class)) {
                fields.required().add(component.getName());
            }
        }
        if (Command.class.isAssignableFrom(type)) { // written by Jackson, from the class
            fields.all().add("type");
            fields.required().add("type");
        }
        return fields;
    }

    static Stream<Class<?>> types() {
        return Stream.concat(Arrays.stream(Command.class.getPermittedSubclasses()),
                Stream.of(CommandBatch.class, Command.PlannedDate.class));
    }

    @ParameterizedTest
    @MethodSource("types")
    void aRecordHasTheFieldsOfItsSchema(Class<?> type) {
        assertThat(inJava(type)).isEqualTo(inContract(Contract.MAIN, type));
    }

    @ParameterizedTest
    @EnumSource(Contract.class)
    void bothContractsHaveTheSameProblem(Contract contract) {
        assertThat(inJava(Problem.class)).isEqualTo(inContract(contract, Problem.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void everyTypeOfCommandHasItsRecord() {
        var command = (Map<String, List<Map<String, String>>>) Contract.MAIN.schemas().get("Command");
        assertThat(command.get("oneOf").stream().map(ref -> ref.get("$ref").replaceFirst(".*/", "")))
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(Command.class.getPermittedSubclasses()).map(Class::getSimpleName).toList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void anEnumHasTheValuesOfItsSchema() {
        Set<String> values = Arrays.stream(Command.OtherRunningTasks.class.getFields())
                .map(field -> field.getAnnotation(JsonProperty.class).value()).collect(Collectors.toSet());
        var schema = (Map<String, Object>) Contract.MAIN.schemas().get("OtherRunningTasks");
        assertThat(values).containsExactlyInAnyOrderElementsOf((List<String>) schema.get("enum"));
    }

    /** A record that lacks optional fields of its schema: the comparison sees them. */
    @Test
    void aForgottenOptionalFieldIsDetected() {
        record Problem(@NotNull String type, @NotNull String title, @NotNull Integer status) {
        }
        assertThat(inJava(Problem.class).required()).isEqualTo(inContract(Contract.MAIN, Problem.class).required());
        assertThat(inJava(Problem.class)).isNotEqualTo(inContract(Contract.MAIN, Problem.class));
    }
}
