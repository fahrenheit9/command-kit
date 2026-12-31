package consumer;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.ScopedCommandExecutionStore;
import ovh.fahrenheit.commandkit.test.InMemoryCommandExecutionStore;
import ovh.fahrenheit.commandkit.store.testkit.ScopedExecutionStoreContract;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Simulates an isolated transaction per caller for testing the contract itself. */
class StoreContractTest extends ScopedExecutionStoreContract {

    private final InMemoryCommandExecutionStore shared = new InMemoryCommandExecutionStore();

    private final ThreadLocal<Integer> pending = ThreadLocal.withInitial(() -> 0);

    private final AtomicInteger committed = new AtomicInteger();

    @Override
    protected ScopedCommandExecutionStore newStore(Runnable beforeReservation) {
        return new ScopedCommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> executeScoped(IdempotencyScope scope, CommandSubmission<R> request,
                                                          CommandReceipt receipt, Supplier<R> handler) {
                try {
                    beforeReservation.run();
                    var result = shared.executeScoped(scope, request, receipt, handler);
                    committed.addAndGet(pending.get());
                    return result;
                } finally {
                    pending.remove();
                }
            }
        };
    }

    @Override
    protected int committedEffects() {
        return committed.get();
    }

    @Override
    protected void writeEffect(String text) {
        pending.set(pending.get() + 1);
    }

    @Test
    void contenderTakesOverAfterRollback() throws Exception {
        // Act & Assert
        verifyConcurrentRollback(() -> { });
    }

    @Test
    void rejectsEffectsThatEscapeRollback() {
        // Arrange
        var leaked = new AtomicInteger();
        var broken = new StoreContractTest() {
            @Override
            protected int committedEffects() {
                return leaked.get();
            }

            @Override
            protected void writeEffect(String text) {
                leaked.incrementAndGet();
            }
        };

        // Act
        var failure = assertThrows(AssertionError.class, () -> broken.verifyConcurrentRollback(() -> { }));

        // Assert
        assertEquals(2, leaked.get());
        assertTrue(failure.getMessage().contains("Only the contender may commit an effect"));
    }

    @Test
    void rejectsAStoreThatForgetsReceiptsBetweenConnections() {
        // Arrange
        var broken = new StoreContractTest() {
            @Override
            protected ScopedCommandExecutionStore newStore(Runnable beforeReservation) {
                return new InMemoryCommandExecutionStore();
            }
        };

        // Act & Assert
        assertThrows(AssertionError.class, broken::replaysOriginalReceiptAndResultAcrossStores);
    }
}
