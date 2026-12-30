package ovh.fahrenheit.commandkit.core;

import ovh.fahrenheit.commandkit.core.CommandObservation.Failure;

/** Refines the gateway category for host-specific failures without changing the exception thrown to the caller. */
@FunctionalInterface
public interface CommandFailureClassifier {

    CommandFailureClassifier DEFAULT = (cause, fallback) -> fallback;

    /**
     * Return the desired observer category or keep the supplied gateway default.
     * The default already accounts for {@link BusinessFailure}. Returning null or throwing
     * a runtime exception retains the default. Do not retain or log the supplied exception.
     */
    Failure classify(RuntimeException cause, Failure fallback);
}
