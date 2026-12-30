package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandFingerprint;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ReplayFingerprintTest {

    private static final String DATA = """
            {"tags":["c","b","a"],"details":{"z":1.10,"a":2},"note":null}
            """;

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .build();

    private static final CommandDecoder DECODER = new CommandDecoder(MAPPER,
            new CommandTypeRegistry(Map.of("update", Update.class)));

    @Test
    void onlyEnvelopePropertiesSupplyRetryMetadata() {
        // Arrange
        record Named(String idempotencyId) implements Command<Void> {
        }
        record Aliased(@JsonAlias("idempotencyId") String reference) implements Command<Void> {
        }
        record Ignored(@JsonIgnore String idempotencyId) implements Command<Void> {
        }
        var registry = new CommandTypeRegistry(Map.of("named", Named.class, "aliased", Aliased.class,
                "ignored", Ignored.class));
        var decoder = new CommandDecoder(MAPPER, registry);
        var data = MAPPER.createObjectNode().put("idempotencyId", "business");

        // Act
        var named = decoder.decode(new CommandEnvelope("named", data, null));
        var aliased = decoder.decode(new CommandEnvelope("aliased", data, null));
        var ignored = decoder.decode(new CommandEnvelope("ignored", data, null));

        // Assert
        assertThat(named.command()).isEqualTo(new Named("business"));
        assertThat(aliased.command()).isEqualTo(new Aliased("business"));
        assertThat(ignored.command()).isEqualTo(new Ignored(null));
        assertThat(named.idempotencyKey()).isNull();
        assertThat(aliased.idempotencyKey()).isNull();
        assertThat(ignored.idempotencyKey()).isNull();
    }

    @Test
    void canonicalizesNestedNamesAndIgnoresWhitespaceAndRetryMetadata() {
        // Arrange
        var reordered = """
                {"note": null, "details":{"a":2,"z":1.10}, "tags":["c","b","a"]}
                """;
        var expected = CommandFingerprinter.SHA256.fingerprint(
                "{\"details\":{\"a\":2,\"z\":1.10},\"note\":null,\"tags\":[\"c\",\"b\",\"a\"]}");

        // Act
        var original = fingerprint(DATA);
        var retry = fingerprint(reordered);

        // Assert
        assertThat(original).isEqualTo(expected).isEqualTo(retry);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {"tags":["a","b","c"],"details":{"a":2,"z":1.10},"note":null}
            """,
            """
            {"tags":["c","b","a"],"details":{"a":2,"z":1.1},"note":null}
            """,
            """
            {"tags":["c","b","a"],"details":{"a":2.0,"z":1.10},"note":null}
            """,
            """
            {"tags":["c","b","a"],"details":{"a":2,"z":1.10}}
            """
    })
    void distinguishesInputChangesEvenWhenJavaValuesCanCoincide(String changed) {
        // Act & Assert
        assertThat(fingerprint(changed)).isNotEqualTo(fingerprint(DATA));
    }

    @Test
    void distinguishesScaleZeroDecimalsFromIntegersWithoutChangingTheirScale() {
        // Arrange
        var decimal = DATA.replace("1.10", "1e0");
        var equivalent = DATA.replace("1.10", "0.1e1");
        var integer = DATA.replace("1.10", "1");
        var expected = CommandFingerprinter.SHA256.fingerprint(
                "{\"details\":{\"a\":2,\"z\":1E+0},\"note\":null,\"tags\":[\"c\",\"b\",\"a\"]}");

        // Act
        var result = fingerprint(decimal);

        // Assert
        assertThat(result).isEqualTo(expected).isEqualTo(fingerprint(equivalent))
                .isNotEqualTo(fingerprint(integer)).isNotEqualTo(fingerprint(DATA.replace("1.10", "1.0")));
    }

    @Test
    void identicalSetInputHasTheSameFingerprintAfterJvmRestart() throws Exception {
        // Arrange
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var expected = fingerprint(DATA);

        // Act
        var process = new ProcessBuilder(java.toString(), "-cp", classpath, ReplayFingerprintTest.class.getName())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();

        try {
            // Assert
            assertThat(process.waitFor(20, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).isZero();
            assertThat(process.inputReader().readLine()).isEqualTo(expected.value());
        } finally {
            process.destroyForcibly();
        }
    }

    public static void main(String[] args) {
        System.out.println(fingerprint(DATA).value());
    }

    record Update(Set<String> tags, Map<String, BigDecimal> details, String note) implements Command<String> {

        Update {
            tags = Set.copyOf(tags);
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static CommandFingerprint fingerprint(String data) {
        var envelope = MAPPER.readValue("""
                {"type":"update","data":%s,"idempotencyId":"%s"}
                """.formatted(data, UUID.randomUUID()), CommandEnvelope.class);

        return DECODER.decode(envelope).fingerprint();
    }
}
