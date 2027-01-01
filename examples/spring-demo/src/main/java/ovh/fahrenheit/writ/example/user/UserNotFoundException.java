package ovh.fahrenheit.writ.example.user;

import ovh.fahrenheit.writ.core.BusinessFailure;

public class UserNotFoundException extends RuntimeException implements BusinessFailure {

    public UserNotFoundException(UserId id) {
        super("Unknown user " + id.value());
    }
}
