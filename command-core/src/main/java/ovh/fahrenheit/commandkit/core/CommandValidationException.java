package ovh.fahrenheit.commandkit.core;

/**
 * Rejects invalid command input before business execution.
 *
 * <p>The message may be exposed to HTTP clients and must not contain sensitive data.
 */
public class CommandValidationException extends RuntimeException {

    public CommandValidationException(String message) {
        super(message);
    }
}
