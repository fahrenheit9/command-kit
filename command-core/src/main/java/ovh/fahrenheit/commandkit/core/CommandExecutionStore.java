package ovh.fahrenheit.commandkit.core;

import java.util.function.Supplier;

/**
 * Coordinates idempotent command execution and atomic persistence in the host application.
 *
 * <p>Implementations must arbitrate concurrent submissions sharing a retry key and
 * persist a new receipt together with the handler result in one transaction.
 * A replay with the same type and payload returns the original receipt without
 * invoking the handler. Reusing a key for different input must raise
 * {@link IdempotencyConflictException}.
 *
 * @param <R> the business result persisted by the host adapter
 */
public interface CommandExecutionStore<R> {

    /**
     * Executes a new submission or resolves an existing execution by its retry key.
     *
     * @param submission the business command and replay comparison metadata
     * @param candidate the receipt to persist if this submission is new
     * @param handler the business operation, invoked only for a new submission
     * @return the persisted receipt for the new or original execution
     * @throws IdempotencyConflictException if the key already identifies different input
     */
    CommandReceipt execute(CommandSubmission<R> submission, CommandReceipt candidate, Supplier<R> handler);
}
