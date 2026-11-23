package ovh.fahrenheit.commandkit.core;

import java.time.Instant;
import java.util.Objects;

/**
 * Describes an accepted command execution without exposing its business result.
 *
 * <p>Identical retries return the original receipt, including its execution ID
 * and acceptance time.
 *
 * @param commandId the server-generated execution identity
 * @param idempotencyKey the client-supplied retry key
 * @param type the external command type name
 * @param acceptedAt the time the execution was accepted
 */
public record CommandReceipt(CommandId commandId, IdempotencyKey idempotencyKey,
                             String type, Instant acceptedAt) {
    public CommandReceipt {
        Objects.requireNonNull(commandId, "Command ID is required");
        Objects.requireNonNull(idempotencyKey, "Idempotency key is required");
        Objects.requireNonNull(type, "Command type is required");
        Objects.requireNonNull(acceptedAt, "Acceptance time is required");
    }
}
