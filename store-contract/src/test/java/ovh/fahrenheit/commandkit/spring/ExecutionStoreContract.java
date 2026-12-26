package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;

import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Each store must use an independent connection to the same committed data. */
abstract class ExecutionStoreContract {

    record Write(String text) implements Command<String> {
    }

    final IdempotencyKey key = new IdempotencyKey(UUID.randomUUID());

    abstract CommandExecutionStore newStore(Runnable beforeReservation);

    abstract int committedEffects();

    abstract void writeEffect(String text);

    CommandSubmission<String> submission(String text) {
        return new CommandSubmission<>(new Write(text), "write", key, CommandFingerprinter.SHA256.fingerprint(text));
    }

    CommandGateway gateway(CommandBus bus) {
        return new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL, newStore(() -> { }), Clock.systemUTC());
    }

    @ParameterizedTest
    @ValueSource(strings = {"first", "different"})
    void competingStoresResolveAgainstTheCommittedWinner(String input) throws Exception {
        // Arrange
        var entered = new CountDownLatch(1);
        var competing = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var bus = CommandBus.builder().register(Write.class, command -> {
            calls.incrementAndGet();
            writeEffect(command.text());
            entered.countDown();
            await(competing);

            return command.text();
        }).build();
        var first = gateway(bus);
        var second = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL,
                newStore(competing::countDown), Clock.systemUTC());

        try (var pool = Executors.newFixedThreadPool(2)) {
            // Act
            var winner = pool.submit(() -> first.execute(submission("first")));
            await(entered);
            var contender = pool.submit(() -> second.execute(submission(input)));
            var original = winner.get(10, TimeUnit.SECONDS);

            // Assert
            assertThat(original.replayed()).isFalse();
            if (input.equals("first")) {
                assertThat(contender.get(10, TimeUnit.SECONDS)).isEqualTo(original.asReplay());
            } else {
                assertThatThrownBy(() -> contender.get(10, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(IdempotencyConflictException.class);
            }

            assertThat(calls.get()).isOne();
            assertThat(committedEffects()).isOne();
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }
}
