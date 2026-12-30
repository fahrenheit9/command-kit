package ovh.fahrenheit.commandkit.core;

/**
 * Marks a runtime exception as an expected business rejection for gateway observers.
 * After authorization, the gateway recognizes the thrown exception itself, never its cause chain.
 * The marker takes precedence over {@link CommandValidationException}. A host
 * {@link CommandFailureClassifier} can override the proposed category.
 * This marker has no effect on exception propagation, transactions or HTTP responses.
 */
public interface BusinessFailure {
}
