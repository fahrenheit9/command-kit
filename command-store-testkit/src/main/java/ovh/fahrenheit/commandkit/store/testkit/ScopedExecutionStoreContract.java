package ovh.fahrenheit.commandkit.store.testkit;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.CommandId;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.ScopedCommandExecutionStore;

import static org.junit.jupiter.api.Assertions.*;

/** Adds namespace isolation checks to the transactional store contract. */
public abstract class ScopedExecutionStoreContract extends ExecutionStoreContract {

    @Override
    protected abstract ScopedCommandExecutionStore newStore(Runnable beforeReservation);

    @Test
    protected final void isolatesGlobalAndOrderedScopeComponents() {
        // Arrange
        var request = submission("same");
        var original = IdempotencyScope.of("a:b", "c");
        var store = newStore(() -> { });

        // Act
        var global = store.execute(request, candidate(), () -> "global");
        var first = store.executeScoped(original, request, candidate(), () -> "first");
        var split = store.executeScoped(IdempotencyScope.of("a", "b:c"), request, candidate(), () -> "split");
        var reversed = store.executeScoped(IdempotencyScope.of("c", "a:b"), request, candidate(), () -> "reversed");
        var other = store.executeScoped(IdempotencyScope.of("A:b", "c"), request, candidate(), () -> "other");
        var retry = newStore(() -> { }).executeScoped(original, request, candidate(), () -> fail("Unexpected dispatch"));

        // Assert
        assertEquals("global", global.result());
        assertEquals("first", first.result());
        assertEquals("split", split.result());
        assertEquals("reversed", reversed.result());
        assertEquals("other", other.result());
        assertEquals(first.asReplay(), retry);
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private CommandReceipt candidate() {
        return new CommandReceipt(CommandId.random(), key, "write", clock().instant());
    }
}
