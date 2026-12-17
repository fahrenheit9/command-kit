package ovh.fahrenheit.commandkit.core;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifies client retries of the same submission, independently of execution or domain IDs.
 *
 * @param value the non-null client-supplied retry UUID
 */
public record IdempotencyKey(UUID value) {
    public IdempotencyKey {
        Objects.requireNonNull(value, "Idempotency key is required");
    }

    @Override
    public String toString() {
        return "IdempotencyKey[redacted]";
    }
}
