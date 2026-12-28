package ovh.fahrenheit.commandkit.spring;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.util.JsonGeneratorDelegate;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.type.LogicalType;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;

import java.math.BigDecimal;

/**
 * Decodes registered JSON command types and fingerprints the supplied JSON data for replay comparison.
 *
 * <p>Uses a private copy of the supplied mapper with strict deserialization rules.
 * Object properties are sorted recursively for comparison, while array order is
 * preserved. Invalid types or payloads are reported as HTTP 400 errors.
 */
public class CommandDecoder {

    // A fixed writer keeps host formatting and serialization rules out of the replay contract.
    private static final ObjectWriter CANONICAL = JsonMapper.builder(JsonFactory.builder()
                    .addDecorator((factory, generator) -> new FingerprintGenerator(generator))
                    .build())
            .enable(JsonNodeFeature.WRITE_PROPERTIES_SORTED)
            .build().writer();

    private final CommandFingerprinter fingerprinter;

    private final ObjectMapper mapper;

    private final CommandTypeRegistry registry;

    public CommandDecoder(ObjectMapper mapper, CommandTypeRegistry registry) {
        this(mapper, registry, CommandFingerprinter.SHA256);
    }

    @Autowired
    public CommandDecoder(ObjectMapper mapper, CommandTypeRegistry registry,
                          @Nullable CommandFingerprinter fingerprinter) {
        this.fingerprinter = fingerprinter == null ? CommandFingerprinter.SHA256 : fingerprinter;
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

    /** Fingerprints the original data tree only when a retry key is present. */
    public CommandSubmission<?> decode(CommandEnvelope envelope) {
        if (envelope.data() == null) {
            throw badRequest("Command data is required");
        }

        if (envelope.data().has("idempotencyId")) {
            throw badRequest("idempotencyId must be supplied in the command envelope only");
        }

        var type = envelope.type();
        var data = envelope.data();
        var registration = registry.registration(type);

        if (!(data instanceof ObjectNode object)) {
            throw badRequest("Command data must be a JSON object");
        }

        try {
            var key = envelope.idempotencyId() == null ? null : new IdempotencyKey(envelope.idempotencyId());
            var fingerprint = key == null ? null : fingerprinter.fingerprint(CANONICAL.writeValueAsBytes(object));
            var command = decodePayload(registration.commandClass(), object);

            return new CommandSubmission<>(command, registration.canonicalName(), key, fingerprint);
        } catch (JacksonException | IllegalArgumentException exception) {
            throw badRequest("Invalid command data");
        }
    }

    private static final class FingerprintGenerator extends JsonGeneratorDelegate {

        FingerprintGenerator(JsonGenerator generator) {
            super(generator);
        }

        @Override
        public JsonGenerator writeNumber(BigDecimal value) {
            // A scale-zero decimal such as 1e0 would otherwise serialize as the integer 1.
            if (value.scale() == 0) {
                return super.writeNumber(value.toString() + "E+0");
            }

            return super.writeNumber(value);
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private Command<?> decodePayload(Class<? extends Command<?>> commandClass, ObjectNode object) {
        return mapper.readerFor(commandClass)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                // Presence and business constraints belong to command validators.
                .without(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .without(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .without(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .without(DeserializationFeature.USE_NULL_FOR_MISSING_REFERENCE_VALUES)
                .readValue(object);
    }

    private ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
