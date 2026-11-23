package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

/**
 * Decodes registered JSON command types and prepares canonical payloads for replay comparison.
 *
 * <p>Uses a private copy of the supplied mapper with strict deserialization rules.
 * Object properties are sorted recursively for comparison, while array order is
 * preserved. Invalid types or payloads are reported as HTTP 400 errors.
 */
@Component
public class CommandDecoder<R> {
    private final ObjectMapper mapper;

    private final CommandTypeRegistry<R> registry;

    public CommandDecoder(ObjectMapper mapper, CommandTypeRegistry<R> registry) {
        this.mapper = mapper.copy();
        this.registry = registry;

        this.mapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
    }

    public CommandSubmission<R> decode(CommandEnvelope envelope) {
        if (!(envelope.data() instanceof ObjectNode data)) {
            throw badRequest("data must be a JSON object");
        }

        if (data.has("idempotencyId")) {
            throw badRequest("idempotencyId must be supplied in the command envelope only");
        }

        try {
            var commandClass = registry.resolve(envelope.type());

            try (var parser = data.traverse(mapper)) {
                Command<R> command = mapper.readerFor(commandClass)
                        .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .with(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                        .with(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                        .with(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                        .readValue(parser);

                var canonical = canonicalPayload(mapper.valueToTree(command));

                return new CommandSubmission<>(command, envelope.type(), new IdempotencyKey(envelope.idempotencyId()),
                        mapper.writeValueAsString(canonical));
            }
        } catch (IllegalArgumentException exception) {
            throw badRequest(exception.getMessage());
        } catch (IOException exception) {
            throw badRequest("Invalid payload for command type: " + envelope.type());
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private com.fasterxml.jackson.databind.JsonNode canonicalPayload(com.fasterxml.jackson.databind.JsonNode node) {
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
