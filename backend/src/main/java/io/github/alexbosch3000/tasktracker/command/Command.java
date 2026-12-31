package io.github.alexbosch3000.tasktracker.command;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;

/**
 * A change sent by a client, one record for each type of the contract. A `switch` without `default` handles them all.
 * Written by hand and compared with api/openapi.yaml by SchemaTest: see decision 31.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
public sealed interface Command {

    UUID id();

    Long sequence();

    UUID taskId();

    /** Keeps the offset of the device: a typed time such as `@9h15` is read with it. */
    OffsetDateTime occurredAt();

    /** Null if the user typed no time: `occurredAt` applies. */
    OffsetDateTime effectiveAt();

    enum OtherRunningTasks {
        @JsonProperty("keep") KEEP,
        @JsonProperty("interrupt") INTERRUPT
    }

    record PlannedDate(@NotNull OffsetDateTime at, @NotNull Boolean dayOnly) {
    }

    @JsonTypeName("create-task")
    record CreateTask(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                      @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt,
                      @NotNull @Size(min = 1, max = 500) String text, @NotNull Boolean start,
                      OtherRunningTasks otherRunningTasks) implements Command {

        /** The `if/then` of the contract. */
        @JsonIgnore
        @AssertTrue(message = "otherRunningTasks is required when start is true")
        public boolean isOtherRunningTasksGiven() {
            return !Boolean.TRUE.equals(start) || otherRunningTasks != null;
        }
    }

    @JsonTypeName("start-task")
    record StartTask(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                     @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt,
                     @NotNull OtherRunningTasks otherRunningTasks) implements Command {
    }

    @JsonTypeName("pause-task")
    record PauseTask(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                     @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt) implements Command {
    }

    @JsonTypeName("finish-task")
    record FinishTask(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                      @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt) implements Command {
    }

    @JsonTypeName("cancel-task")
    record CancelTask(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                      @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt) implements Command {
    }

    @JsonTypeName("reopen-task")
    record ReopenTask(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                      @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt) implements Command {
    }

    /** The fields that can change are JsonNullable. `undefined`: absent, no change. `of(null)`: erased by the user. */
    @JsonTypeName("update-task")
    record UpdateTask(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                      @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt,
                      JsonNullable<@NotNull @Size(min = 1, max = 500) String> title,
                      JsonNullable<@Size(min = 1, max = 500) String> key,
                      JsonNullable<URI> url,
                      JsonNullable<@Size(max = 10000) String> description,
                      JsonNullable<@Size(max = 2000) String> note,
                      JsonNullable<@Valid PlannedDate> plannedStart,
                      JsonNullable<@Valid PlannedDate> plannedEnd,
                      JsonNullable<@NotNull List<@NotNull @Size(min = 1, max = 40) String>> labels)
            implements Command {

        @JsonIgnore
        @AssertTrue(message = "url must have a scheme and 2000 characters at most")
        public boolean isUrlUsable() {
            URI value = url == null ? null : url.orElse(null);
            return value == null || value.isAbsolute() && value.toString().length() <= 2000;
        }
    }

    @JsonTypeName("add-session")
    record AddSession(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                      @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt, @NotNull UUID sessionId,
                      @NotNull OffsetDateTime startedAt, @NotNull OffsetDateTime endedAt) implements Command {
    }

    @JsonTypeName("update-session")
    record UpdateSession(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                         @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt, @NotNull UUID sessionId,
                         OffsetDateTime startedAt, OffsetDateTime endedAt) implements Command {
    }

    @JsonTypeName("remove-session")
    record RemoveSession(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId,
                         @NotNull OffsetDateTime occurredAt, OffsetDateTime effectiveAt,
                         @NotNull UUID sessionId) implements Command {
    }
}
