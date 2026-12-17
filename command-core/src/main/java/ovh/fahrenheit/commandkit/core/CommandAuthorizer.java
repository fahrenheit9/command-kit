package ovh.fahrenheit.commandkit.core;

/** Checks the current caller before execution or replay. Throw to deny the attempt. */
@FunctionalInterface
public interface CommandAuthorizer {

    /** Explicitly allow all submissions, including access to stored results. */
    CommandAuthorizer PERMIT_ALL = command -> {
        // The host has chosen unrestricted access.
    };

    void authorize(Command<?> command);
}
