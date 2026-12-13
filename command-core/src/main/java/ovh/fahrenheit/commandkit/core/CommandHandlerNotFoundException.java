package ovh.fahrenheit.commandkit.core;

/** Raised when the dispatcher has no handler for the exact command class. */
public final class CommandHandlerNotFoundException extends RuntimeException {

    public CommandHandlerNotFoundException(Class<?> commandType) {
        super("No handler found for command " + commandType.getName());
    }
}
