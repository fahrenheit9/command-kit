package ovh.fahrenheit.commandkit.core;

import java.util.function.Supplier;

/**
 * Coordinates idempotent command execution and atomic persistence in the host application.
 *
 * <p>Implement {@link ScopedCommandExecutionStore} to support host-defined retry namespaces.
 *
 * <p>Reserve the key and run the supplier synchronously in the transaction covering
 * the business writes, receipt and result. Roll back the reservation on failure.
 * If the store joins an outer transaction, the returned execution remains provisional
 * until that transaction commits. Never replay another transaction's uncommitted result.
 *
 * <p>Implementations must arbitrate concurrent submissions sharing a retry key and
 * persist a new receipt together with the handler result in one transaction.
 * A replay with the same type and fingerprint returns the original receipt and result without
 * invoking the handler. Reusing a key for different input must raise
 * {@link IdempotencyConflictException}. Retain only comparison metadata, receipt and
 * replay-safe result. Never persist the submission or the command. Reject legacy
 * and unsupported fingerprints as conflicts before invoking the handler.
 *
 * <p>After an uncertain commit, resolve the same key in a fresh transaction. Once
 * a retained entry is deleted a late retry may execute again. For external delivery,
 * persist an outbox entry in the business transaction and deduplicate downstream.
 *
 * @see <a href="https://github.com/fahrenheit9/command-kit/blob/main/docs/adr/0014-execution-guarantees.md">Execution guarantees</a>
 */
public interface CommandExecutionStore {

    /**
     * Executes a new submission or resolves an existing execution by its retry key.
     *
     * All arguments are required. A null supplier result is a completed outcome
     * and must be persisted and replayed just like a non-null value.
     *
     * @param <R> the business result type for this submission
     * @param submission the business command, non-null retry key and fingerprint
     * @param candidate the receipt to persist if this submission is new
     * @param handler the business operation, invoked only for a new submission
     * @return a non-null execution, marked with {@link CommandExecution#asReplay()} on retries
     * @throws IdempotencyConflictException if the key already identifies different input
     */
    <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate, Supplier<R> handler);
}
