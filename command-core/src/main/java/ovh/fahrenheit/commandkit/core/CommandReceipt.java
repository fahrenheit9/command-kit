package ovh.fahrenheit.commandkit.core;

import java.time.Instant;
import java.util.Objects;

/**
 * Describes an accepted command execution without exposing its business result.
 *
 * <p>Identical retries return the original receipt, including its execution ID
 * and acceptance time.
 *
 * @param commandId non-null server-generated execution identity
 * @param idempotencyKey the client-supplied retry key, or null for unkeyed execution
 * @param type non-null external command type name
 * @param acceptedAt non-null time the execution was accepted
 */
public record CommandReceipt(CommandId commandId, IdempotencyKey idempotencyKey,
                             String type, Instant acceptedAt) {
    public CommandReceipt {
        Objects.requireNonNull(commandId, "Command ID is required");
        Objects.requireNonNull(type, "Command type is required");
        Objects.requireNonNull(acceptedAt, "Acceptance time is required");
    }
}
