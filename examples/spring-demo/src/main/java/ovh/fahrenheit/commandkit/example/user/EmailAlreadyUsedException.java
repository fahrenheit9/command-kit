package ovh.fahrenheit.commandkit.example.user;

import ovh.fahrenheit.commandkit.core.BusinessFailure;
import ovh.fahrenheit.commandkit.core.CommandValidationException;

public final class EmailAlreadyUsedException extends CommandValidationException implements BusinessFailure {

    public EmailAlreadyUsedException() {
        super("Email address is already in use");
    }
}
