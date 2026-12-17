package ovh.fahrenheit.commandkit.core;

/** Wraps handler execution with a policy that applies across result types. */
public interface CommandInterceptor {

    <R> R intercept(Command<R> command, CommandChain<R> chain);

    /** First selection step. Return false to skip the context check and interception. */
    default boolean supports(Class<? extends Command<?>> commandType) {
        return true;
    }

    /** Selects this interceptor for a command attempt after type matching. */
    default boolean supports(Class<? extends Command<?>> commandType, CommandContext context) {
        return true;
    }
}
