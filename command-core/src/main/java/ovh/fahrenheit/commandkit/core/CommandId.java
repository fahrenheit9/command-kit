package ovh.fahrenheit.commandkit.core;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifies a server-side command execution independently of its client retry key.
 *
 * @param value the non-null execution UUID
 */
public record CommandId(UUID value) {

    public CommandId {
        Objects.requireNonNull(value, "Command ID is required");
    }

    public static CommandId random() {
        return new CommandId(UUID.randomUUID());
    }
}
