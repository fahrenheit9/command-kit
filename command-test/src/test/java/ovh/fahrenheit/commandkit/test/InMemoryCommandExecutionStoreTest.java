package ovh.fahrenheit.commandkit.test;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;

import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryCommandExecutionStoreTest {

    record Read(String input) implements Command<StringBuilder> {
    }

    record Clear() implements Command<Void> {
    }

    private final RecordingCommandBus bus = new RecordingCommandBus();

    private final InMemoryCommandExecutionStore store = new InMemoryCommandExecutionStore();

    private final CommandSubmission<StringBuilder> request = new CommandSubmission<>(new Read("a"), "read",
            new IdempotencyKey(UUID.randomUUID()), CommandFingerprinter.SHA256.fingerprint("a"));

    @Test
    void replaysByReferenceOnlyWithinScopeAndRejectsConflicts() {
        // Arrange
        var first = gateway("one");
        var second = gateway("two");
        var result = new StringBuilder();
        bus.when(Read.class).thenReturn(result);

        // Act
        var original = first.execute(request);
        var replay = first.execute(request);
        var independent = second.execute(request);

        // Assert
        assertThat(replay).isEqualTo(original.asReplay());
        assertThat(replay.result()).isSameAs(result);
        assertThat(independent.replayed()).isFalse();
        bus.assertDispatchCount(2);

        // Act & Assert
        assertThatThrownBy(() -> first.execute(new CommandSubmission<>(new Clear(), "read",
                request.idempotencyKey(), request.fingerprint()))).isInstanceOf(IdempotencyConflictException.class);
        assertThatThrownBy(() -> first.execute(new CommandSubmission<>(request.command(), "other",
                request.idempotencyKey(), request.fingerprint()))).isInstanceOf(IdempotencyConflictException.class);
        assertThatThrownBy(() -> first.execute(new CommandSubmission<>(new Read("b"), "read",
                request.idempotencyKey(), CommandFingerprinter.SHA256.fingerprint("b"))))
                .isInstanceOf(IdempotencyConflictException.class);

        // Assert
        bus.assertDispatchCount(2);
    }

    @Test
    void allowsRetryAfterFailureAndSerializesConcurrentDuplicates() throws Exception {
        // Arrange
        var gateway = gateway("one");
        var failure = new IllegalStateException();
        bus.when(Read.class).thenThrow(failure);

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(request)).isSameAs(failure);

        // Arrange
        bus.when(Read.class).thenReturn(new StringBuilder());
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            // Act
            var future = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);

                return gateway.execute(request);
            });
            start.await(5, TimeUnit.SECONDS);
            var left = gateway.execute(request);
            var right = future.get(5, TimeUnit.SECONDS);

            // Assert
            assertThat(left.receipt()).isEqualTo(right.receipt());
            assertThat(left.replayed()).isNotEqualTo(right.replayed());
            bus.assertDispatchCount(2);
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private CommandGateway gateway(String tenant) {
        return CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(store)
                .clock(Clock.systemUTC())
                .idempotencyPolicy(IdempotencyPolicy.REQUIRED)
                .scopeResolver(() -> IdempotencyScope.of(tenant))
                .build();
    }
}
