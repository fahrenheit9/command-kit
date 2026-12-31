package ovh.fahrenheit.commandkit.core;

import java.util.Objects;

/**
 * Validates one exact command type before its handler is invoked.
 *
 * <p>Implementations may use external services and must be safe for concurrent use.
 * Throw {@link CommandValidationException} to reject invalid business input.
 *
 * @param <C> the command type to validate
 */
@FunctionalInterface
public interface CommandValidator<C extends Command<?>> {

    /**
     * Return normally to continue. A failure skips subsequent validators and the handler.
     *
     * @throws CommandValidationException for invalid business input, with a safe message
     */
    void validate(C command);

    /**
     * Returns the bound type or null for an unbound validator. Spring can infer the type.
     * The core pipeline requires a binding, for example via {@link #forType}.
     */
    default Class<C> commandType() {
        return null;
    }

    /** Explicit binding for lambdas and validators whose generic type is erased. */
    static <C extends Command<?>> CommandValidator<C> forType(Class<C> type, CommandValidator<C> validator) {
        Objects.requireNonNull(type, "Command type is required");
        Objects.requireNonNull(validator, "Validator is required");

        return new CommandValidator<>() {
            @Override
            public Class<C> commandType() {
                return type;
            }

            @Override
            public void validate(C command) {
                validator.validate(command);
            }
        };
    }
}
