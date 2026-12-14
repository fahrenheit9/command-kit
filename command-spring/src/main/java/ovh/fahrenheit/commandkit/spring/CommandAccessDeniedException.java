package ovh.fahrenheit.commandkit.spring;

/** A command policy rejected the caller. No command or identity data is exposed. */
public final class CommandAccessDeniedException extends RuntimeException {

    private final boolean authenticationRequired;

    public CommandAccessDeniedException(boolean authenticationRequired) {
        super(authenticationRequired ? "Authentication required" : "Access denied");
        this.authenticationRequired = authenticationRequired;
    }

    public boolean authenticationRequired() {
        return authenticationRequired;
    }
}
