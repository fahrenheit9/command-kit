package ovh.fahrenheit.commandkit.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable operation data supplied by the host.
 *
 * @param correlationId tracing ID, generated when null so the accessor always returns a UUID
 * @param attributes non-null host attributes with non-null keys and values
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

    static CommandMetadata forRoot(CommandMetadata explicit, CommandMetadataProvider provider) {
        if (provider == null) {
            return explicit == null ? new CommandMetadata() : explicit;
        }

        var supplied = Objects.requireNonNull(provider.provide(), "Metadata provider must return a map");
        if (explicit == null || explicit.attributes().isEmpty()) {
            return new CommandMetadata(explicit == null ? null : explicit.correlationId(), supplied);
        }

        var merged = new HashMap<>(explicit.attributes());
        supplied.forEach((key, value) -> {
            if (merged.putIfAbsent(key, value) != null) {
                throw new IllegalArgumentException("Duplicate command metadata attribute");
            }
        });

        return new CommandMetadata(explicit.correlationId(), merged);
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
