package io.github.alexbosch3000.tasktracker;

import java.util.stream.Stream;

/** `make run`: the application on ports 8080 and 8081, with a PostgreSQL that disappears with it. */
final class LocalApplication {

    private LocalApplication() {
    }

    public static void main(String[] args) {
        Stream<String> settings = TestDatabase.settings(TestDatabase.shared()).entrySet().stream()
                .map(setting -> "--" + setting.getKey() + "=" + setting.getValue());
        TaskTrackerApplication.main(Stream.concat(settings, Stream.of(args)).toArray(String[]::new));
    }
}
