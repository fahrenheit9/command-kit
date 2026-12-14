package ovh.fahrenheit.commandkit.core;

/** Checks the current caller before execution or replay. Throw to deny the attempt. */
@FunctionalInterface
public interface CommandAuthorizer {

    void authorize(Command<?> command);
}
