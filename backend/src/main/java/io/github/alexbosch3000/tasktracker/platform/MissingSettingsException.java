package io.github.alexbosch3000.tasktracker.platform;

import java.util.List;

/** One line for each setting to correct. */
class MissingSettingsException extends RuntimeException {

    MissingSettingsException(List<String> problems) {
        super(String.join("\n", problems));
    }
}
