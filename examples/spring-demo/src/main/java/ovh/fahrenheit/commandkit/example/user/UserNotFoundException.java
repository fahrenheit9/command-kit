package ovh.fahrenheit.commandkit.example.user;

import ovh.fahrenheit.commandkit.core.BusinessFailure;

public class UserNotFoundException extends RuntimeException implements BusinessFailure {

    public UserNotFoundException(UserId id) {
        super("Unknown user " + id.value());
    }
}
