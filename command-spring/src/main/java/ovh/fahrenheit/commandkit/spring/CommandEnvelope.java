package ovh.fahrenheit.commandkit.spring;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** A command payload with an optional retry UUID. Omit the field for direct dispatch. */
public record CommandEnvelope(
        @NotBlank String type,
        @NotNull JsonNode data,
        @JsonDeserialize(using = RetryKeyDeserializer.class) UUID idempotencyId) {

    @Override
    public String toString() {
        return "CommandEnvelope[data redacted]";
    }

    /** Prevent Jackson from silently coercing a supplied empty key to an unkeyed request. */
    static final class RetryKeyDeserializer extends ValueDeserializer<UUID> {

        @Override
        public UUID deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.hasToken(JsonToken.VALUE_STRING)) {
                var value = parser.getString();

                try {
                    var uuid = UUID.fromString(value);

                    if (uuid.toString().equalsIgnoreCase(value)) {
                        return uuid;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Report the same error for all malformed keys.
                }
            }

            return context.reportInputMismatch(UUID.class, "idempotencyId must be a UUID");
        }

        @Override
        public UUID getNullValue(DeserializationContext context) {
            return context.reportInputMismatch(UUID.class, "Omit idempotencyId or provide a UUID");
        }

        @Override
        public UUID getAbsentValue(DeserializationContext context) {
            return null;
        }
    }
}
