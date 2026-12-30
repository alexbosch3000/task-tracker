package spike;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record CommandBatch(@NotNull UUID deviceId, @NotNull OffsetDateTime sentAt,
                           @NotNull @Size(min = 1, max = 200) List<@NotNull @Valid Command> commands) {}
