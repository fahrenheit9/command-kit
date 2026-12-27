package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ovh.fahrenheit.commandkit.core.Command;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CommandDiagnosticsTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void formatsSubmissionsWithoutCallingCommandToString(boolean keyed) {
        // Arrange
        var mapper = JsonMapper.builder().build();
        var registry = new CommandTypeRegistry(Map.of("register", Register.class));
        var decoder = new CommandDecoder(mapper, registry);
        var data = mapper.readTree("""
                {"name":"synthetic-user","password":"synthetic-secret"}
                """);
        var key = keyed ? UUID.randomUUID() : null;
        var envelope = new CommandEnvelope("register", data, key);

        // Act
        var submission = decoder.decode(envelope);
        var diagnostics = "%s %s".formatted(envelope, submission);

        // Assert
        assertThat(diagnostics).doesNotContain("synthetic-user", "synthetic-secret");
        assertThat(submission.command()).isEqualTo(new Register("synthetic-user", "synthetic-secret"));
        assertThat(submission).isEqualTo(decoder.decode(envelope));

        if (keyed) {
            assertThat(submission.idempotencyKey().value()).isEqualTo(key);
            assertThat(diagnostics).doesNotContain(key.toString(), submission.fingerprint().value());
        }
    }

    record Register(String name, @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String password)
            implements Command<String> {

        @Override
        public String toString() {
            throw new AssertionError("Diagnostics must never format the command");
        }
    }
}
