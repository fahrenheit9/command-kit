package ovh.fahrenheit.commandkit.example.user;

import ovh.fahrenheit.commandkit.core.CommandValidationException;

public final class EmailAlreadyUsedException extends CommandValidationException {

    public EmailAlreadyUsedException() {
        super("Email address is already in use");
    }
}
