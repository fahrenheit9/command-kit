package ovh.fahrenheit.commandkit.spring;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.Set;
import java.util.UUID;

/** A command payload with an optional retry UUID. Omit the field for direct dispatch. */
@JsonDeserialize(using = CommandEnvelope.EnvelopeDeserializer.class)
public record CommandEnvelope(
        @NotBlank String type,
        @NotNull JsonNode data,
        UUID idempotencyId) {

    @Override
    public String toString() {
        return "CommandEnvelope[data redacted]";
    }

    /** Read decimal tokens before the host mapper can turn them into doubles. */
    static final class EnvelopeDeserializer extends ValueDeserializer<CommandEnvelope> {

        private static final Set<String> FIELDS = Set.of("type", "data", "idempotencyId");

        private static final ObjectReader READER = JsonMapper.builder()
                .enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
                .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .build().reader();

        @Override
        public CommandEnvelope deserialize(JsonParser parser, DeserializationContext context) {
            var envelope = READER.readTree(parser);

            if (!envelope.isObject() || !FIELDS.containsAll(envelope.propertyNames())
                    || !envelope.path("type").isString() || !envelope.path("data").isObject()) {
                return context.reportInputMismatch(CommandEnvelope.class, "Invalid command envelope");
            }

            return new CommandEnvelope(envelope.get("type").stringValue(), envelope.get("data"),
                    retryKey(envelope.get("idempotencyId"), context));
        }

        ////////////////////
        // HELPER METHODS
        ////////////////////

        private UUID retryKey(JsonNode node, DeserializationContext context) {
            if (node == null) {
                return null;
            }

            if (node.isString()) {
                var value = node.stringValue();

                try {
                    var uuid = UUID.fromString(value);

                    if (uuid.toString().equalsIgnoreCase(value)) {
                        return uuid;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Report the same error for all malformed keys.
                }
            }

            return context.reportInputMismatch(UUID.class, "Omit idempotencyId or provide a UUID");
        }
    }
}
