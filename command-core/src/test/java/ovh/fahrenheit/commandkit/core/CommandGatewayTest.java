package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;

class CommandGatewayTest {
    @Test
    void executionStoreOwnsReplayAndHandlersReceiveOnlyBusinessData() {
        // Arrange
        var calls = new AtomicInteger();

        var key = new IdempotencyKey(UUID.randomUUID());

        var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

        var original = new CommandReceipt(CommandId.random(), key, "Example", Instant.EPOCH);

        var replay = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate,
                                                    Supplier<R> handler) {
                return new CommandExecution<>(original, null, true);
            }
        };

        var bus = CommandDispatcher.builder().register(ExampleCommand.class, command -> {
            calls.incrementAndGet();
            return "Business result";
        }).build();

        var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL, replay, clock);

        // Act
        var execution = gateway.execute(new CommandSubmission<>(new ExampleCommand("Hello"), "Example", key,
                CommandFingerprinter.SHA256.fingerprint("{}")));

        // Assert
        assertThat(execution.replayed()).isTrue();
        assertThat(execution.receipt()).isSameAs(original);
        assertThat(calls).hasValue(0);
        assertThat(execution.receipt().commandId().value()).isNotEqualTo(key.value());
    }

    @Test
    void newExecutionHasAnIndependentServerCommandId() {
        // Arrange
        var key = new IdempotencyKey(UUID.randomUUID());

        var store = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate,
                                                    Supplier<R> handler) {
                return new CommandExecution<>(candidate, handler.get());
            }
        };

        var bus = CommandDispatcher.builder().register(ExampleCommand.class, ExampleCommand::content).build();

        var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL,
                store, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        // Act
        var execution = gateway.execute(new CommandSubmission<>(new ExampleCommand("Hello"), "Example", key,
                CommandFingerprinter.SHA256.fingerprint("{}")));

        // Assert
        assertThat(execution.result()).isEqualTo("Hello");
        assertThat(execution.receipt().idempotencyKey()).isEqualTo(key);
        assertThat(execution.receipt().commandId().value()).isNotEqualTo(key.value());
        assertThat(execution.receipt().acceptedAt()).isEqualTo(Instant.EPOCH);
    }

    @ParameterizedTest
    @EnumSource(IdempotencyPolicy.class)
    void policyControlsStorageAndExecution(IdempotencyPolicy policy) {
        // Arrange
        var calls = new AtomicInteger();
        var writes = new AtomicInteger();
        var bus = CommandBus.builder().register(ExampleCommand.class, command -> {
            calls.incrementAndGet();

            return command.content();
        }).build();

        var store = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate,
                                                          Supplier<R> handler) {
                writes.incrementAndGet();

                return new CommandExecution<>(candidate, handler.get());
            }
        };

        var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL, store, Clock.systemUTC(), policy, null);
        var command = new ExampleCommand("Hello");
        var unkeyed = new CommandSubmission<>(command, "Example");
        var keyed = new CommandSubmission<>(command, "Example", new IdempotencyKey(UUID.randomUUID()),
                CommandFingerprinter.SHA256.fingerprint("{}"));

        // Act & Assert
        if (policy == IdempotencyPolicy.REQUIRED) {
            assertThatThrownBy(() -> gateway.execute(unkeyed)).isInstanceOf(IdempotencyPolicyException.class);
        } else {
            assertThat(gateway.execute(unkeyed).result()).isEqualTo("Hello");
        }

        // Assert
        assertThat(writes).hasValue(0);

        // Act & Assert
        if (policy == IdempotencyPolicy.DISABLED) {
            assertThatThrownBy(() -> gateway.execute(keyed)).isInstanceOf(IdempotencyPolicyException.class);
        } else {
            assertThat(gateway.execute(keyed).result()).isEqualTo("Hello");
        }

        // Assert
        assertThat(writes).hasValue(policy == IdempotencyPolicy.DISABLED ? 0 : 1);
        assertThat(calls).hasValue(policy == IdempotencyPolicy.OPTIONAL ? 2 : 1);
    }

    @Test
    void missingStoreNeverSilentlyDiscardsAKey() {
        // Arrange
        var gateway = new CommandGateway(CommandBus.builder().build());
        var keyed = new CommandSubmission<>(new ExampleCommand("Hello"), "Example",
                new IdempotencyKey(UUID.randomUUID()), CommandFingerprinter.SHA256.fingerprint("{}"));

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(keyed)).isInstanceOf(IdempotencyPolicyException.class);
    }

    public record ExampleCommand(String content) implements Command<String> {
    }
}
