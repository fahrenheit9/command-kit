package ovh.fahrenheit.commandkit.example.user;

public class UserNotFoundException extends RuntimeException {

    public UserNotFoundException(UserId id) {
        super("Unknown user " + id.value());
    }
}
