package ovh.fahrenheit.commandkit.core;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable operation data supplied by the host.
 *
 * @param correlationId tracing ID, generated if absent
 * @param attributes host-defined attributes shared by nested commands
 */
public record CommandMetadata(UUID correlationId, Map<String, String> attributes) {

    public CommandMetadata {
        if (correlationId == null) {
            correlationId = UUID.randomUUID();
        }

        attributes = Map.copyOf(Objects.requireNonNull(attributes, "Attributes are required"));
        attributes.forEach((key, value) -> {
            validate(key);
            validate(value);
        });
    }

    /** Starts an operation with empty attributes. */
    public CommandMetadata() {
        this(null, Map.of());
    }

    @Override
    public String toString() {
        return "CommandMetadata[correlationId=" + correlationId + "]";
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static void validate(String value) {
        if (value.isBlank() || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Metadata fields must be non-blank and free of control characters");
        }
    }
}
