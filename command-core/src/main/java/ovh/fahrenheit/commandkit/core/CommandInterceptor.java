package ovh.fahrenheit.commandkit.core;

/** Wraps handler execution with a policy that applies across result types. */
public interface CommandInterceptor {
    <R> R intercept(Command<R> command, CommandChain<R> chain);

    default boolean supports(Class<? extends Command<?>> commandType) {
        return true;
    }
}
