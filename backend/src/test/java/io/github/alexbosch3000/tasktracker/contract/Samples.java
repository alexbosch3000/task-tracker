package io.github.alexbosch3000.tasktracker.contract;

import java.util.List;
import java.util.stream.Stream;

/** Invented commands, written as a client sends them. */
final class Samples {

    static final String BASE = """
            "id": "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c1001", "sequence": 42,
            "taskId": "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c2001", "occurredAt": "2026-12-30T09:40:00.123+01:00\"""";
    static final String SESSION = "\"sessionId\": \"0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c4001\"";
    static final String URL = "https://tasks.example.org/";

    static final List<String> VALID = List.of(
            command("create-task", """
                    "text": "ABC-123 Incident", "start": true, "otherRunningTasks": "interrupt\""""),
            command("start-task", """
                    "otherRunningTasks": "keep", "effectiveAt": "2026-12-30T09:15:00.123+01:00\""""),
            command("pause-task", ""),
            command("finish-task", ""),
            command("cancel-task", ""),
            command("reopen-task", ""),
            command("update-task", """
                    "title": "New title", "key": null, "url": "https://tasks.example.org/browse/ABC-1", "labels": [],
                    "plannedStart": null, "plannedEnd": {"at": "2027-01-04T00:00:00+01:00", "dayOnly": true}"""),
            command("add-session", SESSION + """
                    , "startedAt": "2026-12-30T08:00:00.123+01:00", "endedAt": "2026-12-30T08:30:00.123+01:00\""""),
            command("update-session", SESSION + ", \"endedAt\": \"2026-12-30T08:45:00.123+01:00\""),
            command("remove-session", SESSION));

    private Samples() {
    }

    static String command(String type, String fields) {
        return "{\"type\": \"" + type + "\", " + BASE + (fields.isEmpty() ? "" : ", " + fields) + "}";
    }

    static String batch(String... commands) {
        return """
                {"deviceId": "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c0001", "sentAt": "2026-12-30T09:41:00.000+01:00",
                 "commands": [%s]}""".formatted(String.join(", ", commands));
    }

    /** `name`: a text of this length. */
    private static String text(String name, String start, int length) {
        return "\"" + name + "\": \"" + start + "x".repeat(length - start.length()) + "\"";
    }

    private static List<String> create(String name, String fields) {
        return List.of(name, batch(command("create-task", fields)));
    }

    private static List<String> update(String name, String fields) {
        return List.of(name, batch(command("update-task", fields)));
    }

    /** A pause where one text is replaced by another. */
    private static List<String> pause(String name, String from, String to) {
        String pause = command("pause-task", "");
        if (!pause.contains(from)) {
            throw new IllegalArgumentException(from);
        }
        return List.of(name, batch(pause.replace(from, to)));
    }

    private static String[] pauses(int count) {
        return Stream.generate(() -> command("pause-task", "")).limit(count).toArray(String[]::new);
    }

    /** Name of the case, then the body. Each one breaks one rule of the contract. */
    static Stream<List<String>> invalid() {
        return Stream.of(
                pause("unknown type", "pause-task", "delete-task"),
                pause("no type", "\"type\": \"pause-task\", ", ""),
                pause("no id", "\"id\": \"0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c1001\",", ""),
                pause("identifier that is not a uuid", "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c1001", "1"),
                pause("no sequence", "\"sequence\": 42,", ""),
                pause("sequence 0", "42", "0"),
                pause("sequence as a text", "42", "\"42\""),
                pause("sequence with decimals", "42", "42.5"),
                pause("date without offset", ".123+01:00", ""),
                create("start without otherRunningTasks", "\"text\": \"Incident\", \"start\": true"),
                create("empty text", "\"text\": \"\", \"start\": false"),
                create("text of 501 characters", text("text", "", 501) + ", \"start\": false"),
                List.of("unknown otherRunningTasks", batch(command("start-task", "\"otherRunningTasks\": \"stop\""))),
                List.of("no session on add-session", batch(command("add-session", ""))),
                update("title set to null", "\"title\": null"),
                update("labels set to null", "\"labels\": null"),
                update("label of 41 characters", "\"labels\": [\"" + "x".repeat(41) + "\"]"),
                update("key of 501 characters", text("key", "", 501)),
                update("url without a scheme", "\"url\": \"tasks\""),
                update("url of 2001 characters", text("url", URL, 2001)),
                update("planned date without dayOnly", "\"plannedEnd\": {\"at\": \"2027-01-04T00:00:00+01:00\"}"),
                List.of("null command", batch("null")),
                List.of("no command", batch()),
                List.of("201 commands", batch(pauses(201))));
    }

    /** Valid bodies at the edge of the contract. */
    static Stream<List<String>> limits() {
        return Stream.of(
                create("text of 500 characters, no start", text("text", "", 500) + ", \"start\": false"),
                update("url of 2000 characters", text("url", URL, 2000)),
                update("url with the scheme of an application", "\"url\": \"tasks-app://task/1\""),
                update("every field erased", """
                        "key": null, "url": null, "description": null, "note": null, "plannedStart": null,
                        "plannedEnd": null"""),
                List.of("field of a later version", batch(command("pause-task", "\"mood\": \"good\""))),
                List.of("date in UTC without milliseconds",
                        batch(command("pause-task", "\"effectiveAt\": \"2026-12-30T08:40:00Z\""))),
                List.of("200 commands", batch(pauses(200))));
    }
}
