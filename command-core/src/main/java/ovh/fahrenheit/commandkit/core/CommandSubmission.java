package ovh.fahrenheit.commandkit.core;

import java.util.Objects;

/**
 * Combines a business command with the metadata needed for idempotent execution.
 *
 * @param <R> result type of the submitted command
 * @param command the decoded business command
 * @param type the external command type name used for replay comparison
 * @param idempotencyKey the optional client-supplied retry key
 * @param fingerprint the versioned input fingerprint, required for keyed submissions
 */
public record CommandSubmission<R>(Command<R> command, String type, IdempotencyKey idempotencyKey,
                                   CommandFingerprint fingerprint) {

    public CommandSubmission {
        Objects.requireNonNull(command, "Command is required");
        Objects.requireNonNull(type, "Command type is required");

        if (idempotencyKey != null) {
            Objects.requireNonNull(fingerprint, "Command fingerprint is required");
        } else if (fingerprint != null) {
            throw new IllegalArgumentException("A fingerprint requires an idempotency key");
        }
    }

    /** Creates an unkeyed submission. A gateway requiring keys rejects it before dispatch. */
    public CommandSubmission(Command<R> command, String type) {
        this(command, type, null, null);
    }

    @Override
    public String toString() {
        return "CommandSubmission[redacted]";
    }
}
