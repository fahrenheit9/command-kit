package ovh.fahrenheit.commandkit.core;

/**
 * Marks a business command handled by the command bus.
 *
 * <p>Implementations carry business payload only. Client retry keys and execution
 * metadata belong to {@link CommandSubmission} and {@link CommandReceipt}.
 *
 * <p>Use {@code Command<Void>} when there is no business result. For other types,
 * document whether a successful handler can return null.
 *
 * @param <R> the declared business result type
 * @see CommandExecution
 */
public interface Command<R> {
}
