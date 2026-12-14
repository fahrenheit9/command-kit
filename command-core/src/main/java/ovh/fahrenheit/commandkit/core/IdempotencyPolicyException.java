package ovh.fahrenheit.commandkit.core;

/** The retry key or its resolved scope violates the gateway policy. */
public final class IdempotencyPolicyException extends IllegalArgumentException {

    public IdempotencyPolicyException(String message) {
        super(message);
    }
}
