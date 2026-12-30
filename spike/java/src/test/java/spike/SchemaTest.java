package spike;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.yaml.snakeyaml.Yaml;

/** Hand-written types drift without a sound when an optional field is added to the contract. This comparison makes it fail. */
class SchemaTest {
    static final Map<String, Object> SCHEMAS = schemas();

    record Fields(Set<String> all, Set<String> required) {}

    @SuppressWarnings("unchecked")
    static Map<String, Object> schemas() {
        try (var reader = Files.newBufferedReader(Path.of(System.getProperty("contracts"), "openapi.yaml"))) {
            Map<String, Map<String, Map<String, Object>>> contract = new Yaml().load(reader);
            return contract.get("components").get("schemas");
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Fields of a schema, those of its `allOf` included. */
    @SuppressWarnings("unchecked")
    static Fields contract(Map<String, Object> schema) {
        if (schema.get("$ref") instanceof String ref) {
            return contract((Map<String, Object>) SCHEMAS.get(ref.substring(ref.lastIndexOf('/') + 1)));
        }
        Fields fields = new Fields(new TreeSet<>(((Map<String, Object>) schema.getOrDefault("properties", Map.of())).keySet()),
                new TreeSet<>((List<String>) schema.getOrDefault("required", List.of())));
        for (Map<String, Object> part : (List<Map<String, Object>>) schema.getOrDefault("allOf", List.of())) {
            fields.all().addAll(contract(part).all());
            fields.required().addAll(contract(part).required());
        }
        return fields;
    }

    static Fields contract(Class<?> type) {
        return contract(Map.of("$ref", type.getSimpleName()));
    }

    static Fields java(Class<?> type) {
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
        return Stream.concat(Arrays.stream(Command.class.getPermittedSubclasses()), Stream.of(CommandBatch.class, Command.PlannedDate.class));
    }

    @ParameterizedTest
    @MethodSource("types")
    void aRecordHasTheFieldsOfItsSchema(Class<?> type) {
        assertThat(java(type)).isEqualTo(contract(type));
    }

    @Test
    @SuppressWarnings("unchecked")
    void anEnumHasTheValuesOfItsSchema() throws Exception {
        Set<String> values = Arrays.stream(Command.OtherRunningTasks.class.getFields())
                .map(field -> field.getAnnotation(JsonProperty.class).value()).collect(Collectors.toSet());
        assertThat(values).containsExactlyInAnyOrderElementsOf((List<String>) ((Map<String, Object>) SCHEMAS.get("OtherRunningTasks")).get("enum"));
    }

    /** The spike writes a part of `Task` only: the comparison sees what is missing. */
    @Test
    void aForgottenOptionalFieldIsDetected() {
        assertThat(contract(CommandResponse.Task.class).all()).contains("url").hasSizeGreaterThan(java(CommandResponse.Task.class).all().size());
        assertThat(java(CommandResponse.Task.class)).isNotEqualTo(contract(CommandResponse.Task.class));
    }
}
