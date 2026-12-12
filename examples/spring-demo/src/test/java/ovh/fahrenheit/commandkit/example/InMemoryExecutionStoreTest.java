package ovh.fahrenheit.commandkit.example;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.example.infrastructure.InMemoryExecutionStore;
import ovh.fahrenheit.commandkit.example.user.UserId;
import ovh.fahrenheit.commandkit.example.user.command.CreateUserCommand;

import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryExecutionStoreTest {

    private final CommandSubmission<UserId> submission = new CommandSubmission<>(
            new CreateUserCommand("Ada"), "CreateUser", new IdempotencyKey(UUID.randomUUID()), "{\"name\":\"Ada\"}");

    @Test
    void concurrentSubmissionsExecuteOnlyOnce() throws Exception {
        // Setup
        var calls = new AtomicInteger();
        var bus = CommandBus.builder().register(CreateUserCommand.class, command -> {
            calls.incrementAndGet();

            return new UserId(UUID.randomUUID());
        }).build();

        var gateway = new CommandGateway(bus, new InMemoryExecutionStore(), Clock.systemUTC());
        var start = new CyclicBarrier(2);

        try (var pool = Executors.newFixedThreadPool(2)) {
            // Exercise
            var first = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);

                return gateway.execute(submission);
            });
            var second = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);

                return gateway.execute(submission);
            });

            var left = first.get(5, TimeUnit.SECONDS);
            var right = second.get(5, TimeUnit.SECONDS);

            // Verify
            assertThat(left.receipt()).isEqualTo(right.receipt());
            assertThat(left.result()).isEqualTo(right.result());
            assertThat(left.replayed()).isNotEqualTo(right.replayed());
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    void handlerFailureLeavesTheKeyAvailableForRetry() {
        // Setup
        var calls = new AtomicInteger();
        var bus = CommandBus.builder().register(CreateUserCommand.class, command -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("Transient failure");
            }

            return new UserId(UUID.randomUUID());
        }).build();

        var gateway = new CommandGateway(bus, new InMemoryExecutionStore(), Clock.systemUTC());

        // Exercise & Verify
        assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(IllegalStateException.class);

        // Exercise
        var accepted = gateway.execute(submission);
        var replay = gateway.execute(submission);

        // Verify
        assertThat(replay).isEqualTo(accepted.asReplay());
        assertThat(calls).hasValue(2);
    }
}
