package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class IdempotentCommandGatewayTest {
    @Test
    void executionStoreOwnsReplayAndHandlersReceiveOnlyBusinessData() {
        var calls = new AtomicInteger();

        var key = new IdempotencyKey(UUID.randomUUID());

        var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

        var original = new CommandReceipt(CommandId.random(), key, "Example", Instant.EPOCH);

        CommandExecutionStore<String> replay = (submission, candidate, handler) -> original;

        var bus = CommandDispatcher.builder().register(ExampleCommand.class, command -> {
            calls.incrementAndGet();
            return "Business result";
        }).build();

        var gateway = new IdempotentCommandGateway<>(bus, replay, clock);

        var receipt = gateway.submit(new CommandSubmission<>(new ExampleCommand("Hello"), "Example", key, "{}"));

        assertThat(receipt).isSameAs(original);
        assertThat(calls).hasValue(0);
        assertThat(receipt.commandId().value()).isNotEqualTo(key.value());
    }

    @Test
    void newExecutionHasAnIndependentServerCommandId() {
        var key = new IdempotencyKey(UUID.randomUUID());

        CommandExecutionStore<String> store = (submission, candidate, handler) -> {
            assertThat(handler.get()).isEqualTo("Hello");
            return candidate;
        };

        var bus = CommandDispatcher.builder().register(ExampleCommand.class, ExampleCommand::content).build();

        var gateway = new IdempotentCommandGateway<>(bus, store, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        var receipt = gateway.submit(new CommandSubmission<>(new ExampleCommand("Hello"), "Example", key, "{}"));

        assertThat(receipt.idempotencyKey()).isEqualTo(key);
        assertThat(receipt.commandId().value()).isNotEqualTo(key.value());
        assertThat(receipt.acceptedAt()).isEqualTo(Instant.EPOCH);
    }

    public record ExampleCommand(String content) implements Command<String> {
    }
}
