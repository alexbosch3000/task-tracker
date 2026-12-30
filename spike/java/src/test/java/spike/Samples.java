package spike;

import java.util.List;
import java.util.stream.Stream;

/** Invented commands, written as a client sends them. */
final class Samples {
    static final String BASE = """
            "id": "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c1001", "sequence": 42,
            "taskId": "0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c2001", "occurredAt": "2026-12-30T09:40:00.123+01:00\"""";
    static final String SESSION = "\"sessionId\": \"0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c4001\"";

    static final List<String> VALID = List.of(
            command("create-task", "\"text\": \"ABC-123 Incident\", \"start\": true, \"otherRunningTasks\": \"interrupt\""),
            command("start-task", "\"otherRunningTasks\": \"keep\", \"effectiveAt\": \"2026-12-30T09:15:00.123+01:00\""),
            command("pause-task", ""),
            command("finish-task", ""),
            command("cancel-task", ""),
            command("reopen-task", ""),
            command("update-task", """
                    "title": "New title", "key": null, "url": "https://acme.example/browse/ABC-1", "labels": [],
                    "plannedStart": null, "plannedEnd": {"at": "2027-01-04T00:00:00+01:00", "dayOnly": true}"""),
            command("add-session", SESSION + ", \"startedAt\": \"2026-12-30T08:00:00.123+01:00\", \"endedAt\": \"2026-12-30T08:30:00.123+01:00\""),
            command("update-session", SESSION + ", \"endedAt\": \"2026-12-30T08:45:00.123+01:00\""),
            command("remove-session", SESSION));

    static String command(String type, String fields) {
        return "{\"type\": \"" + type + "\", " + BASE + (fields.isEmpty() ? "" : ", " + fields) + "}";
    }

    static String batch(String... commands) {
        return "{\"deviceId\": \"0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c0001\", \"sentAt\": \"2026-12-30T09:41:00.000+01:00\", \"commands\": ["
                + String.join(", ", commands) + "]}";
    }

    /** Name of the case, then the body. Each one breaks one rule of the contract. */
    static Stream<List<String>> invalid() {
        String pause = command("pause-task", "");
        return Stream.of(
                List.of("unknown type", batch(command("delete-task", ""))),
                List.of("no type", batch("{" + BASE + "}")),
                List.of("start without otherRunningTasks", batch(command("create-task", "\"text\": \"Incident\", \"start\": true"))),
                List.of("unknown otherRunningTasks", batch(command("start-task", "\"otherRunningTasks\": \"stop\""))),
                List.of("no id", batch(pause.replaceFirst("\"id\": \"[^\"]*\",", ""))),
                List.of("no sequence", batch(pause.replace("\"sequence\": 42,", ""))),
                List.of("sequence 0", batch(pause.replace("42", "0"))),
                List.of("sequence as a text", batch(pause.replace("42", "\"42\""))),
                List.of("sequence with decimals", batch(pause.replace("42", "42.5"))),
                List.of("date without offset", batch(pause.replace(".123+01:00", ""))),
                List.of("identifier that is not a uuid", batch(pause.replace("0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c1001", "1"))),
                List.of("no session on add-session", batch(command("add-session", ""))),
                List.of("empty text", batch(command("create-task", "\"text\": \"\", \"start\": false"))),
                List.of("text of 501 characters", batch(command("create-task", "\"text\": \"" + "x".repeat(501) + "\", \"start\": false"))),
                List.of("label of 41 characters", batch(command("update-task", "\"labels\": [\"" + "x".repeat(41) + "\"]"))),
                List.of("key of 501 characters", batch(command("update-task", "\"key\": \"" + "x".repeat(501) + "\""))),
                List.of("planned date without dayOnly", batch(command("update-task", "\"plannedEnd\": {\"at\": \"2027-01-04T00:00:00+01:00\"}"))),
                List.of("title set to null", batch(command("update-task", "\"title\": null"))),
                List.of("labels set to null", batch(command("update-task", "\"labels\": null"))),
                List.of("url without a scheme", batch(command("update-task", "\"url\": \"acme\""))),
                List.of("url of 2001 characters", batch(command("update-task", "\"url\": \"https://acme.example/" + "x".repeat(1980) + "\""))),
                List.of("null command", batch("null")),
                List.of("no command", batch()),
                List.of("201 commands", batch(Stream.generate(() -> pause).limit(201).toArray(String[]::new))));
    }

    /** Valid bodies at the edge of the contract. */
    static Stream<List<String>> limits() {
        return Stream.of(
                List.of("text of 500 characters, no start", batch(command("create-task", "\"text\": \"" + "x".repeat(500) + "\", \"start\": false"))),
                List.of("url of 2000 characters", batch(command("update-task", "\"url\": \"https://acme.example/" + "x".repeat(1979) + "\""))),
                List.of("url with the scheme of an application", batch(command("update-task", "\"url\": \"acme-app://task/1\""))),
                List.of("every field erased", batch(command("update-task", """
                        "key": null, "url": null, "description": null, "note": null, "plannedStart": null, "plannedEnd": null"""))),
                List.of("field of a later version", batch(command("pause-task", "\"mood\": \"good\""))),
                List.of("date in UTC without milliseconds", batch(command("pause-task", "\"effectiveAt\": \"2026-12-30T08:40:00Z\""))),
                List.of("200 commands", batch(Stream.generate(() -> command("pause-task", "")).limit(200).toArray(String[]::new))));
    }

    private Samples() {}
}
