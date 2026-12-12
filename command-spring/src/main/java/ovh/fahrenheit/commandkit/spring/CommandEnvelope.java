package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.io.IOException;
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
    static final class RetryKeyDeserializer extends JsonDeserializer<UUID> {

        @Override
        public UUID deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.hasToken(JsonToken.VALUE_STRING)) {
                var value = parser.getText();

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
        public UUID getNullValue(DeserializationContext context) throws JsonMappingException {
            return context.reportInputMismatch(UUID.class, "Omit idempotencyId or provide a UUID");
        }

        @Override
        public UUID getAbsentValue(DeserializationContext context) {
            return null;
        }
    }
}
