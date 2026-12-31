package io.github.alexbosch3000.tasktracker.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.alexbosch3000.tasktracker.Instance;
import io.github.alexbosch3000.tasktracker.TestDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;

class RequiredSettingsTest {

    static final List<String> NAMES = RequiredSettings.NAMES;
    static final List<String> SECRETS = List.of("DATABASE_PASSWORD", "MASTER_KEY");

    @TempDir
    Path folder;

    static MockEnvironment complete() {
        MockEnvironment environment = new MockEnvironment();
        TestDatabase.settings("jdbc:postgresql://db.example.org/tasks", "invented-user", "invented-password")
                .forEach(environment::setProperty);
        return environment;
    }

    static MockEnvironment without(String name) {
        MockEnvironment environment = complete();
        environment.setProperty(name, "");
        return environment;
    }

    @Test
    void theSevenSettingsOfTheAdminContractAreChecked() throws IOException {
        String contract = Files.readString(Path.of("../api/openapi-admin.yaml"));
        String line = contract.substring(contract.indexOf("`DATABASE_URL`")).lines().findFirst().orElseThrow();
        assertThat(line.replaceAll("[`.]", "").split(", ")).containsExactlyElementsOf(NAMES).hasSize(7);
    }

    @Test
    void aCompleteEnvironmentIsAccepted() {
        RequiredSettings.check(complete());
    }

    @ParameterizedTest
    @FieldSource("NAMES")
    void aMissingSettingIsNamedAlone(String name) {
        assertThatThrownBy(() -> RequiredSettings.check(without(name))).isInstanceOf(MissingSettingsException.class)
                .message().startsWith(name + " is not set").doesNotContain("invented", "\n");
    }

    @ParameterizedTest
    @FieldSource("SECRETS")
    void aSecretIsReadFromItsFile(String name) throws IOException {
        MockEnvironment environment = without(name);
        environment.setProperty(name + "_FILE", Files.writeString(folder.resolve("secret"), "from-file\n").toString());
        RequiredSettings.check(environment);
        assertThat(environment.getProperty(name)).isEqualTo("from-file");
    }

    @Test
    void theFileWinsOverTheVariable() throws IOException {
        MockEnvironment environment = complete();
        environment.setProperty("MASTER_KEY_FILE", Files.writeString(folder.resolve("secret"), "from-file").toString());
        RequiredSettings.check(environment);
        assertThat(environment.getProperty("MASTER_KEY")).isEqualTo("from-file");
    }

    @ParameterizedTest
    @FieldSource("SECRETS")
    void aFileThatCannotBeUsedIsRefusedWithoutItsPath(String name) throws IOException {
        MockEnvironment absent = without(name);
        absent.setProperty(name + "_FILE", folder.resolve("absent").toString());
        assertThatThrownBy(() -> RequiredSettings.check(absent))
                .hasMessage(name + ": the file named by " + name + "_FILE cannot be read (NoSuchFileException)");

        MockEnvironment empty = without(name);
        empty.setProperty(name + "_FILE", Files.writeString(folder.resolve("empty"), "\n").toString());
        assertThatThrownBy(() -> RequiredSettings.check(empty))
                .hasMessage(name + ": the file named by " + name + "_FILE is empty");
    }

    @ParameterizedTest
    @ValueSource(strings = {"DATABASE_URL", "OIDC_ISSUER"})
    void onlySecretsAreReadFromFiles(String name) throws IOException {
        MockEnvironment environment = without(name);
        environment.setProperty(name + "_FILE", Files.writeString(folder.resolve("value"), "x").toString());
        assertThatThrownBy(() -> RequiredSettings.check(environment)).hasMessage(name + " is not set");
    }

    /** The real start: one readable message, with every name, instead of the error of the first bean that fails. */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void theApplicationStopsAndNamesEveryMissingSetting(CapturedOutput output) {
        Map<String, String> settings = new HashMap<>(TestDatabase.settings("jdbc:postgresql://db.example.org/tasks",
                "invented-user", "invented-password"));
        settings.put("DATABASE_URL", "");
        settings.put("MASTER_KEY", "");
        assertThatThrownBy(() -> Instance.start(settings)).isInstanceOf(MissingSettingsException.class);
        assertThat(output).contains("APPLICATION FAILED TO START", "DATABASE_URL is not set",
                "MASTER_KEY is not set, and neither is MASTER_KEY_FILE").doesNotContain("invented", "\tat ", "\\tat ");
    }
}
