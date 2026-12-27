package ovh.fahrenheit.commandkit.core;

import ovh.fahrenheit.commandkit.core.CommandObservation.Failure;

/** Refines the gateway category for host-specific failures without changing the exception thrown to the caller. */
@FunctionalInterface
public interface CommandFailureClassifier {

    CommandFailureClassifier DEFAULT = (cause, fallback) -> fallback;

    Failure classify(RuntimeException cause, Failure fallback);
}
