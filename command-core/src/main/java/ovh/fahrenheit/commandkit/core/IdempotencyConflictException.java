package ovh.fahrenheit.commandkit.core;

/**
 * Signals that a client retry key was reused with a different command type or payload.
 */
public class IdempotencyConflictException extends RuntimeException {
    public IdempotencyConflictException() {
        super("This idempotencyId is already associated with a different command");
    }
}
