package ovh.fahrenheit.commandkit.core;

import java.util.function.Supplier;

/**
 * A store that partitions retry keys by scope. All guarantees of
 * {@link CommandExecutionStore} apply independently to each scope.
 */
public interface ScopedCommandExecutionStore extends CommandExecutionStore {

    /**
     * Use the complete (scope, submission.idempotencyKey()) pair for reservation,
     * uniqueness, lookup and persistence. Never fall back to another scope on a miss.
     * The candidate receipt retains the original client key. All arguments,
     * including the scope, are required. Return a non-null execution even
     * when the supplied handler returns null.
     */
    <R> CommandExecution<R> executeScoped(IdempotencyScope scope, CommandSubmission<R> submission,
                                          CommandReceipt candidate, Supplier<R> handler);

    /** Preserves global lookup for callers using the original store interface. */
    @Override
    default <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate,
                                             Supplier<R> handler) {
        return executeScoped(IdempotencyScope.GLOBAL, submission, candidate, handler);
    }
}
