package ovh.fahrenheit.commandkit.core;

import java.util.Objects;

/**
 * Combines a business command with the metadata needed for idempotent execution.
 *
 * @param <R> result type of the submitted command
 * @param command non-null decoded business command
 * @param type non-null external command type name used for replay comparison
 * @param idempotencyKey client retry key, or null for an unkeyed submission
 * @param fingerprint versioned input fingerprint, null exactly when the key is null
 */
public record CommandSubmission<R>(Command<R> command, String type, IdempotencyKey idempotencyKey,
                                   CommandFingerprint fingerprint) {

    /**
     * Creates a submission with either both retry fields or neither.
     *
     * @throws NullPointerException if command or type is null, or a key lacks a fingerprint
     * @throws IllegalArgumentException if a fingerprint is supplied without a key
     */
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
