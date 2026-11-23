package ovh.fahrenheit.commandkit.core;

/** Dispatches a command to its registered handler and returns its application result. */
public interface CommandBus {
    <R> R dispatch(Command<R> command);
}
