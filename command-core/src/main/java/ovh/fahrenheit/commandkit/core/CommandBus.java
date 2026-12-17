package ovh.fahrenheit.commandkit.core;

/** Dispatches a command to its registered handler and returns its application result. */
public interface CommandBus {

    static CommandBusBuilder builder() {
        return new CommandBusBuilder();
    }

    <R> R dispatch(Command<R> command);
}
