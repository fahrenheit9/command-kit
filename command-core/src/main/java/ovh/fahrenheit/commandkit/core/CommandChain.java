package ovh.fahrenheit.commandkit.core;

/**
 * Continues the current execution with the same command.
 *
 * @param <R> the business result type
 */
@FunctionalInterface
public interface CommandChain<R> {

    /**
     * Runs the remaining pipeline synchronously. Repeated calls can repeat business side effects.
     *
     * @return the downstream result, possibly null
     */
    R proceed();
}
