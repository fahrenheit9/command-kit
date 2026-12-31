package ovh.fahrenheit.commandkit.core;

/** Dispatches a command to its registered handler and returns its application result. */
public interface CommandBus {

    /**
     * Creates a builder for explicit registrations without framework discovery.
     */
    static CommandBusBuilder builder() {
        return new CommandBusBuilder();
    }

    /**
     * Runs the configured pipeline synchronously. The built-in bus selects a handler by
     * exact runtime class. Direct calls bypass gateway receipts, retry lookup and gateway observers.
     * Validator and handler failures propagate to the caller.
     *
     * @param <R> declared business result type
     * @param command non-null command payload
     * @return the business result, possibly null even for a non-void command
     * @see CommandExecution
     * @throws CommandHandlerNotFoundException if dispatch reaches an unregistered type
     * @throws CommandValidationException if a business validator rejects the input
     */
    <R> R dispatch(Command<R> command);
}
