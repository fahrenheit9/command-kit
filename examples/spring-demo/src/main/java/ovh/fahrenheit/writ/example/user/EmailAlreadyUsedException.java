package ovh.fahrenheit.writ.example.user;

import ovh.fahrenheit.writ.core.BusinessFailure;
import ovh.fahrenheit.writ.core.CommandValidationException;

public final class EmailAlreadyUsedException extends CommandValidationException implements BusinessFailure {

    public EmailAlreadyUsedException() {
        super("Email address is already in use");
    }
}
