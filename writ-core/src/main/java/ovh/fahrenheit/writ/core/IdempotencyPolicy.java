package ovh.fahrenheit.writ.core;

/** Controls whether the gateway accepts a client retry key. */
public enum IdempotencyPolicy {
    DISABLED,
    OPTIONAL,
    REQUIRED
}
