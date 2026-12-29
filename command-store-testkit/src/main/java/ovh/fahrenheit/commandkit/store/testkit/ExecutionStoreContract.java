package ovh.fahrenheit.commandkit.store.testkit;

import org.junit.jupiter.api.Test;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Extend in a Jupiter test with isolated storage per test and no surrounding transaction.
 * Register {@link Write} with a nullable String result. Each store must share committed
 * data and acquire its own transaction and connection for concurrent calls.
 */
public abstract class ExecutionStoreContract {

    /** Test command for hosts that register result formats by command class. */
    public record Write(String text) implements Command<String> {
    }

    /** Available during fixture setup for stores that preallocate key rows. */
    protected final IdempotencyKey key = new IdempotencyKey(UUID.randomUUID());

    /** Invoke the callback after acquiring a connection, immediately before reservation. */
    protected abstract CommandExecutionStore newStore(Runnable beforeReservation);

    /** Count committed business writes in this test's isolated data set. */
    protected abstract int committedEffects();

    /** Write one effect in the same transaction as the handler. */
    protected abstract void writeEffect(String text);

    /** Override to control candidate receipt timestamps. */
    protected Clock clock() {
        return Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC);
    }

    protected final CommandSubmission<String> submission(String text) {
        return new CommandSubmission<>(new Write(text), "write", key, CommandFingerprinter.SHA256.fingerprint(text));
    }

    protected final CommandGateway gateway(CommandBus bus) {
        return CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(newStore(() -> { }))
                .clock(clock())
                .build();
    }

    @Test
    protected final void replaysOriginalReceiptAndResultAcrossStores() {
        // Arrange
        var bus = writingBus();
        var request = submission("first");

        // Act
        var first = gateway(bus).execute(request);
        var retry = gateway(bus).execute(request);

        // Assert
        assertFalse(first.replayed());
        assertEquals("saved:first", first.result());
        assertEquals(key, first.receipt().idempotencyKey());
        assertEquals("write", first.receipt().type());
        assertEquals(first.asReplay(), retry);
        assertEquals(1, committedEffects());
    }

    @Test
    protected final void replaysNullWithoutDispatch() {
        // Arrange
        var bus = CommandBus.builder().register(Write.class, command -> {
            writeEffect(command.text());
            return null;
        }).build();

        // Act
        var first = gateway(bus).execute(submission("first"));
        var retry = gateway(writingBus()).execute(submission("first"));

        // Assert
        assertNull(first.result());
        assertEquals(first.asReplay(), retry);
        assertEquals(1, committedEffects());
    }

    @Test
    protected final void rejectsChangedFingerprintOrTypeWithoutReplacingTheWinner() {
        // Arrange
        var bus = writingBus();
        var request = submission("first");
        var first = gateway(bus).execute(request);
        var differentType = new CommandSubmission<>(request.command(), "write.v2", key, request.fingerprint());

        // Act & Assert
        assertThrows(IdempotencyConflictException.class, () -> gateway(bus).execute(submission("different")));
        assertThrows(IdempotencyConflictException.class, () -> gateway(bus).execute(differentType));
        assertEquals(first.asReplay(), gateway(bus).execute(request));

        // Assert
        assertEquals(1, committedEffects());
    }

    @Test
    protected final void rollsBackEffectsAndReleasesTheKeyForRetry() {
        // Arrange
        var failure = new IllegalStateException("Handler failed");
        var failing = CommandBus.builder().register(Write.class, command -> {
            writeEffect(command.text());
            throw failure;
        }).build();
        var request = submission("first");

        // Act & Assert
        assertSame(failure, assertThrows(IllegalStateException.class, () -> gateway(failing).execute(request)));

        // Assert
        assertEquals(0, committedEffects());

        // Act
        var retry = gateway(writingBus()).execute(request);

        // Assert
        assertFalse(retry.replayed());
        assertEquals("saved:first", retry.result());
        assertEquals(1, committedEffects());
    }

    @Test
    protected final void competingIdenticalSubmissionReplaysTheWinner() throws Exception {
        // Act & Assert
        compete("first");
    }

    @Test
    protected final void competingChangedSubmissionConflictsWithTheWinner() throws Exception {
        // Act & Assert
        compete("different");
    }

    /**
     * Optional test for explicit cleanup. Call from a separate test, supplying the persisted
     * completion instant and a cleanup operation with an exclusive cutoff.
     */
    protected final void verifyExpiry(Supplier<Instant> completedAt, Consumer<Instant> deleteBefore) {
        // Arrange
        var bus = writingBus();
        var request = submission("first");
        var original = gateway(bus).execute(request);
        var completion = completedAt.get();

        // Act
        deleteBefore.accept(completion);

        // Act & Assert
        assertEquals(original.asReplay(), gateway(bus).execute(request));

        // Act
        deleteBefore.accept(completion.plusSeconds(1));
        var fresh = gateway(bus).execute(submission("different"));

        // Assert
        assertFalse(fresh.replayed());
        assertNotEquals(original.receipt().commandId(), fresh.receipt().commandId());
        assertEquals("saved:different", fresh.result());
        assertEquals(2, committedEffects());
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private CommandBus writingBus() {
        return CommandBus.builder().register(Write.class, command -> {
            writeEffect(command.text());
            return "saved:" + command.text();
        }).build();
    }

    private void compete(String input) throws Exception {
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
        var second = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(newStore(competing::countDown))
                .clock(clock())
                .build();
        var pool = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());

        try {
            // Act
            var winner = pool.submit(() -> first.execute(submission("first")));
            await(entered);
            var contender = pool.submit(() -> second.execute(submission(input)));
            var original = winner.get(10, TimeUnit.SECONDS);

            // Assert
            assertFalse(original.replayed());
            if (input.equals("first")) {
                assertEquals(original.asReplay(), contender.get(10, TimeUnit.SECONDS));
            } else {
                var failure = assertThrows(ExecutionException.class, () -> contender.get(10, TimeUnit.SECONDS));
                assertInstanceOf(IdempotencyConflictException.class, failure.getCause());
            }

            assertEquals(1, calls.get());
            assertEquals(1, committedEffects());
        } finally {
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for the competing transaction");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }
}
