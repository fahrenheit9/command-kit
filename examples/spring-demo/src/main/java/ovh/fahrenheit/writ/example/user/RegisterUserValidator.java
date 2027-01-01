package ovh.fahrenheit.writ.example.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ovh.fahrenheit.writ.core.CommandValidator;
import ovh.fahrenheit.writ.example.user.command.RegisterUserCommand;

public final class RegisterUserValidator implements CommandValidator<RegisterUserCommand> {

    private static final Logger log = LoggerFactory.getLogger(RegisterUserValidator.class);

    private final UserRepository users;

    public RegisterUserValidator(UserRepository users) {
        this.users = users;
    }

    @Override
    public void validate(RegisterUserCommand command) {
        if (users.findByEmail(command.email()).isPresent()) {
            throw new EmailAlreadyUsedException();
        }

        log.info("Command RegisterUser validated");
    }
}
