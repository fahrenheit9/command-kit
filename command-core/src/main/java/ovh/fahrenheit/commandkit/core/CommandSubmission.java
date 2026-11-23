package ovh.fahrenheit.commandkit.core;

import java.util.Objects;

/**
 * Combines a business command with the metadata needed for idempotent execution.
 *
 * @param command the decoded business command
 * @param type the external command type name used for replay comparison
 * @param idempotencyKey the client-supplied retry key
 * @param payload the canonical payload used to compare retries
 */
public record CommandSubmission<R>(Command<R> command, String type, IdempotencyKey idempotencyKey, String payload) {
    public CommandSubmission {
        Objects.requireNonNull(command, "Command is required");
        Objects.requireNonNull(type, "Command type is required");
        Objects.requireNonNull(idempotencyKey, "Idempotency key is required");
        Objects.requireNonNull(payload, "Canonical command payload is required");
    }
}
