package ovh.fahrenheit.commandkit.core;

/** Wraps handler execution with a policy that applies across result types. */
public interface CommandInterceptor {

    <R> R intercept(Command<R> command, CommandChain<R> chain);

    /**
     * Checks the command type first. Defaults to {@code true}.
     * The pipeline evaluates {@code supports(type) && supports(type, context)},
     * so returning {@code false} skips the context check and interception.
     * Keep this predicate free of side effects.
     */
    default boolean supports(Class<? extends Command<?>> commandType) {
        return true;
    }

    /**
     * Narrows selection for this attempt only after {@link #supports(Class)} succeeds.
     * Both predicates must pass. The default {@code true} preserves type-only selection.
     * Keep this predicate free of side effects.
     */
    default boolean supports(Class<? extends Command<?>> commandType, CommandContext context) {
        return true;
    }
}
