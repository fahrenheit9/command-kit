package ovh.fahrenheit.commandkit.spring;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.type.LogicalType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;

/**
 * Decodes registered JSON command types and prepares canonical payloads for replay comparison.
 *
 * <p>Uses a private copy of the supplied mapper with strict deserialization rules.
 * Object properties are sorted recursively for comparison, while array order is
 * preserved. Invalid types or payloads are reported as HTTP 400 errors.
 */
public class CommandDecoder {

    private final ObjectMapper mapper;

    private final CommandTypeRegistry registry;

    public CommandDecoder(ObjectMapper mapper, CommandTypeRegistry registry) {
        this.mapper = mapper.rebuild()
                .enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .withCoercionConfig(LogicalType.Integer, config -> config
                        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
                .withCoercionConfig(LogicalType.Textual, config -> config
                        .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                .withCoercionConfig(LogicalType.Enum, config ->
                        config.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail))
                .build();
        this.registry = registry;
    }

    // A host gateway or bus can route commands without local handler metadata.
    @Autowired(required = false)
    void checkMappings(CommandGatewayConfiguration defaults, CommandBus bus) {
        if (bus instanceof CommandHandlerScanner scanner) {
            scanner.checkExposedCommands(registry.commandClasses());
        }
    }

    /** Canonicalizes the decoded payload only when a retry key is present. */
    public CommandSubmission<?> decode(CommandEnvelope envelope) {
        if (envelope.data() == null) {
            throw badRequest("Command data is required");
        }

        if (envelope.data().has("idempotencyId")) {
            throw badRequest("idempotencyId must be supplied in the command envelope only");
        }

        var command = decodePayload(envelope.type(), envelope.data());

        if (envelope.idempotencyId() == null) {
            return new CommandSubmission<>(command, envelope.type());
        }

        try {
            var canonical = canonicalPayload(mapper.valueToTree(command));

            return new CommandSubmission<>(command, envelope.type(), new IdempotencyKey(envelope.idempotencyId()),
                    mapper.writeValueAsString(canonical));
        } catch (JacksonException | IllegalArgumentException exception) {
            throw badRequest("Invalid command data");
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private Command<?> decodePayload(String type, JsonNode data) {
        var commandClass = registry.resolve(type);

        if (!(data instanceof ObjectNode object)) {
            throw badRequest("Command data must be a JSON object");
        }

        try {
            return mapper.readerFor(commandClass)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    // Presence and business constraints belong to command validators.
                    .without(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                    .without(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                    .without(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                    .without(DeserializationFeature.USE_NULL_FOR_MISSING_REFERENCE_VALUES)
                    .readValue(object);
        } catch (JacksonException | IllegalArgumentException exception) {
            throw badRequest("Invalid command data");
        }
    }

    private JsonNode canonicalPayload(JsonNode node) {
        if (node.isObject()) {
            var canonical = mapper.createObjectNode();

            var names = new java.util.ArrayList<>(node.propertyNames());
            java.util.Collections.sort(names);
            names.forEach(name -> canonical.set(name, canonicalPayload(node.get(name))));

            return canonical;
        }

        if (node.isArray()) {
            var canonical = mapper.createArrayNode();

            node.forEach(value -> canonical.add(canonicalPayload(value)));

            return canonical;
        }

        return node;
    }

    private ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
