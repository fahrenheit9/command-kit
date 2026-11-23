package ovh.fahrenheit.commandkit.core;

/**
 * Validates one exact command type before its handler is invoked.
 *
 * <p>Implementations may use external services and must be safe for concurrent use.
 * Throw {@link CommandValidationException} to reject invalid business input.
 *
 * @param <C> the command type to validate
 */
public interface CommandValidator<C extends Command<?>> {

    Class<C> commandType();

    void validate(C command);
}
