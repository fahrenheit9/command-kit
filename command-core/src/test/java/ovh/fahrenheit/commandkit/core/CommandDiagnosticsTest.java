package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CommandDiagnosticsTest {

    @Test
    void formatsReceiptsAndReplaysWithoutExposingKeysOrFormattingResults() {
        // Arrange
        var key = new IdempotencyKey(UUID.randomUUID());
        var receipt = new CommandReceipt(CommandId.random(), key, "register", Instant.EPOCH);
        var result = new Object() {
            @Override
            public String toString() {
                throw new AssertionError("Diagnostics must never format the result");
            }
        };
        var execution = new CommandExecution<>(receipt, result);

        // Act
        var replay = execution.asReplay();
        var diagnostics = "%s %s %s %s".formatted(key, receipt, execution, replay);

        // Assert
        assertThat(diagnostics).doesNotContain(key.value().toString());
        assertThat(replay.result()).isSameAs(result);
        assertThat(replay.receipt().idempotencyKey()).isEqualTo(new IdempotencyKey(key.value()));
        assertThat(replay.toString()).contains(receipt.commandId().value().toString(), "replayed=true");
    }
}
