package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.type.LogicalType;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;

import java.io.IOException;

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
        this.mapper = mapper.copy();
        this.registry = registry;

        this.mapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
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
        } catch (IOException | IllegalArgumentException exception) {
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

        try (var parser = object.traverse(mapper)) {
            return mapper.readerFor(commandClass)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                    .with(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                    .with(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                    .readValue(parser);
        } catch (IOException | IllegalArgumentException exception) {
            throw badRequest("Invalid command data");
        }
    }

    private JsonNode canonicalPayload(JsonNode node) {
        if (node.isObject()) {
            var canonical = mapper.createObjectNode();

            var names = new java.util.ArrayList<String>();

            node.fieldNames().forEachRemaining(names::add);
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
