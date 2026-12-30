package spike;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Only the part of the answer that the spike needs. */
public record CommandResponse(List<Result> results, State state) {
    public enum Outcome {
        @JsonProperty("applied") APPLIED,
        @JsonProperty("duplicate") DUPLICATE,
        @JsonProperty("to-review") TO_REVIEW
    }

    public record Result(UUID commandId, Outcome outcome, UUID taskId) {}

    public record State(OffsetDateTime serverTime, List<Task> tasks, List<Object> labels, List<Object> providers,
                        List<Object> sources, int toReviewCount) {}

    public record Task(UUID id, String title, String key, String workState, List<String> labels, long closedWorkSeconds,
                       int interruptions) {}
}
