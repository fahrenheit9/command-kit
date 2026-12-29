package ovh.fahrenheit.commandkit.core;

/**
 * Signals invalid command input.
 *
 * <p>The default MVC advice returns HTTP 400 without the exception message.
 * Hosts may opt into public validation codes or override the mapping with their own advice.
 * Keep sensitive data out of messages even when clients receive only a code.
 */
public class CommandValidationException extends RuntimeException {

    public CommandValidationException(String message) {
        super(message);
    }
}
