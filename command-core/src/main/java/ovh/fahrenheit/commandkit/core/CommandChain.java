package ovh.fahrenheit.commandkit.core;

/**
 * Continues the current execution with the same command.
 *
 * @param <R> the business result type
 */
@FunctionalInterface
public interface CommandChain<R> {

    R proceed();
}
