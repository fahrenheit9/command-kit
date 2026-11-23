package ovh.fahrenheit.commandkit.core;

/**
 * Marks a business command handled by the command bus.
 *
 * <p>Implementations carry business payload only. Client retry keys and execution
 * metadata belong to {@link CommandSubmission} and {@link CommandReceipt}.
 */
public interface Command<R> {
}
