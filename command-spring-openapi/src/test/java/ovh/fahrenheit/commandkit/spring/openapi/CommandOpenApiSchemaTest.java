package ovh.fahrenheit.commandkit.spring.openapi;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CommandOpenApiSchemaTest {

    private static final String COMMANDS_PATH = "/commands";

    private static final String REQUEST_SCHEMA = "/post/requestBody/content/application~1json/schema";

    private static final String FIRST = "create";

    private static final String SECOND = "update";

    private static final String EARLY_ALIAS = "a/b";

    private static final String LATE_ALIAS = "z~v1";

    private static final String FIRST_REF = "#/components/schemas/Command1";

    private static final String SECOND_REF = "#/components/schemas/Command2";

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void canonicalAndAliasOrderIsStableWhenRegistrationsShareAClass() {
        // Arrange
        var forward = CommandTypeRegistry.builder()
                .register(FIRST, Save.class, LATE_ALIAS)
                .register(SECOND, Save.class, EARLY_ALIAS)
                .build();
        var reverse = CommandTypeRegistry.builder()
                .register(SECOND, Save.class, EARLY_ALIAS)
                .register(FIRST, Save.class, LATE_ALIAS)
                .build();
        var generator = new CommandOpenApi(mapper, IdempotencyPolicy.OPTIONAL);

        // Act
        var document = generator.generate(forward, COMMANDS_PATH);
        var reordered = generator.generate(reverse, COMMANDS_PATH);
        var schema = document.required("paths").required(COMMANDS_PATH).at(REQUEST_SCHEMA);
        var mapping = schema.at("/discriminator/mapping");

        // Assert
        assertThat(document.toString()).isEqualTo(reordered.toString());
        assertThat(schema.required("oneOf").size()).isEqualTo(2);
        assertThat(mapping.propertyNames()).containsExactly(FIRST, LATE_ALIAS, EARLY_ALIAS, SECOND);
        assertThat(mapping.required(FIRST).asString()).isEqualTo(FIRST_REF);
        assertThat(mapping.required(LATE_ALIAS).asString()).isEqualTo(FIRST_REF);
        assertThat(mapping.required(SECOND).asString()).isEqualTo(SECOND_REF);
        assertThat(mapping.required(EARLY_ALIAS).asString()).isEqualTo(SECOND_REF);
        assertThat(document.at("/components/schemas/Command1/properties/type/enum"))
                .extracting(node -> node.asString()).containsExactly(FIRST, LATE_ALIAS);
        assertThat(document.at("/components/schemas/Command2/properties/type/enum"))
                .extracting(node -> node.asString()).containsExactly(EARLY_ALIAS, SECOND);
    }

    @Test
    void requiredKeysAndNestedShapesAreDescribedWithoutClassNames() {
        // Arrange
        var registry = CommandTypeRegistry.builder().register("save", Save.class).build();

        // Act
        var document = new CommandOpenApi(mapper, IdempotencyPolicy.REQUIRED).generate(registry, COMMANDS_PATH);
        var envelope = document.at("/components/schemas/Command1");
        var fields = envelope.at("/properties/data/properties");

        // Assert
        assertThat(document.required("paths").required(COMMANDS_PATH)
                .at("/post/responses/400/content/application~1problem+json/schema")
                .has("properties")).isFalse();
        assertThat(envelope.required("required").toString()).contains("idempotencyId");
        assertThat(envelope.at("/properties/data/required/0").asString()).isEqualTo("id");
        assertThat(fields.at("/id/format").asString()).isEqualTo("uuid");
        assertThat(fields.at("/active/type").asString()).isEqualTo("boolean");
        assertThat(fields.at("/mode/type").asString()).isEqualTo("string");
        assertThat(fields.at("/date/type").asString()).isEqualTo("string");
        assertThat(fields.at("/amounts/additionalProperties/type").asString()).isEqualTo("number");
        var reference = fields.at("/children/items/$ref").asString();
        assertThat(reference).startsWith("#/components/schemas/Shape");
        assertThat(document.at(reference.substring(1)).required("properties")).isEqualTo(fields);
        assertThat(document.at("/components/schemas/Result1/anyOf/0/items/type").asString()).isEqualTo("integer");
        assertThat(document.toString()).doesNotContain("Save", "Mode", "java.util", "ovh.fahrenheit");
    }

    @Test
    void disabledPolicyAndVoidResultOmitKeyAndBody() {
        // Arrange
        var registry = CommandTypeRegistry.builder().register("clear", Clear.class).build();

        // Act
        var document = new CommandOpenApi(mapper, IdempotencyPolicy.DISABLED).generate(registry, COMMANDS_PATH);
        var responses = document.required("paths").required(COMMANDS_PATH).at("/post/responses");

        // Assert
        assertThat(document.at("/components/schemas/Command1/properties").has("idempotencyId")).isFalse();
        assertThat(responses.has("200")).isFalse();
        assertThat(responses.required("204").has("content")).isFalse();
    }

    @Test
    void emptyRegistryDoesNotAdvertiseAnOperation() {
        // Arrange
        var registry = CommandTypeRegistry.builder().build();

        // Act
        var document = new CommandOpenApi(mapper, IdempotencyPolicy.OPTIONAL).generate(registry, COMMANDS_PATH);

        // Assert
        assertThat(document.required("paths").isEmpty()).isTrue();
    }

    enum Mode {
        FULL, PARTIAL
    }

    record Save(@JsonProperty(required = true) UUID id, boolean active, Mode mode, Optional<LocalDate> date,
                Map<String, BigDecimal> amounts, List<Save> children) implements Command<List<Integer>> {
    }

    record Clear() implements Command<Void> {
    }
}
