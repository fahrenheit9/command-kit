package ovh.fahrenheit.commandkit.core;

/** The presence or absence of a retry key violates the gateway policy. */
public final class IdempotencyPolicyException extends IllegalArgumentException {

    public IdempotencyPolicyException(String message) {
        super(message);
    }
}
