package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class CommandNullabilityTest {

    private static final String TYPE = "lookup";

    private static final Lookup COMMAND = new Lookup();

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "found")
    void ordinaryResultsSurviveDispatchAndReplayWrapping(String result) {
        // Arrange
        var bus = CommandBus.builder().register(Lookup.class, command -> result).build();
        var gateway = new CommandGateway(bus);
        var submission = new CommandSubmission<>(COMMAND, TYPE);

        // Act
        var execution = gateway.execute(submission);
        var replay = execution.asReplay();

        // Assert
        assertThat(submission.idempotencyKey()).isNull();
        assertThat(submission.fingerprint()).isNull();
        assertThat(execution.receipt().idempotencyKey()).isNull();
        assertThat(execution.replayed()).isFalse();
        assertThat(execution.result()).isEqualTo(result);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.receipt()).isSameAs(execution.receipt());
        assertThat(replay.result()).isEqualTo(result);
    }

    @Test
    void nullResultStillRequiresAReceiptForAKeyedExecution() {
        // Arrange
        var key = new IdempotencyKey(UUID.randomUUID());
        var fingerprint = CommandFingerprinter.SHA256.fingerprint(TYPE);
        var submission = new CommandSubmission<>(COMMAND, TYPE, key, fingerprint);
        var receipt = new CommandReceipt(CommandId.random(), key, TYPE, Instant.EPOCH);

        // Act
        var execution = new CommandExecution<String>(receipt, null);

        // Assert
        assertThat(submission.fingerprint()).isEqualTo(fingerprint);
        assertThat(execution.receipt().idempotencyKey()).isEqualTo(submission.idempotencyKey());
        assertThat(execution.result()).isNull();

        // Act & Assert
        assertThatNullPointerException().isThrownBy(() -> new CommandExecution<String>(null, null));
    }

    @Test
    void unkeyedExecutionStillRequiresCommandAndReceiptFields() {
        // Arrange
        var id = CommandId.random();

        // Act & Assert
        assertThatNullPointerException().isThrownBy(() -> new CommandSubmission<>(null, TYPE));
        assertThatNullPointerException().isThrownBy(() -> new CommandSubmission<>(COMMAND, null));
        assertThatNullPointerException().isThrownBy(() -> new CommandReceipt(null, null, TYPE, Instant.EPOCH));
        assertThatNullPointerException().isThrownBy(() -> new CommandReceipt(id, null, null, Instant.EPOCH));
        assertThatNullPointerException().isThrownBy(() -> new CommandReceipt(id, null, TYPE, null));
    }

    @Test
    void rootRequiresAnAttemptIdAndMetadataEvenWithoutAParent() {
        // Arrange
        var id = CommandId.random();
        var metadata = new CommandMetadata(null, Map.of());

        // Act
        var root = new CommandContext(id, null, metadata);

        // Assert
        assertThat(root.causationId()).isNull();
        assertThat(root.correlationId()).isNotNull().isEqualTo(metadata.correlationId());

        // Act & Assert
        assertThatNullPointerException().isThrownBy(() -> new CommandContext(null, null, metadata));
        assertThatNullPointerException().isThrownBy(() -> new CommandContext(id, null, null));
    }

    @Test
    void nullCallbackResultStillClosesTheHostScope() {
        // Arrange
        var correlationId = UUID.randomUUID();
        var metadata = new CommandMetadata(correlationId, Map.of());

        // Act
        var result = CommandContext.withMetadata(metadata, () -> null);

        // Assert
        assertThat(result).isNull();
        assertThat(metadata.correlationId()).isEqualTo(correlationId);
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }

    private record Lookup() implements Command<String> {
    }
}
