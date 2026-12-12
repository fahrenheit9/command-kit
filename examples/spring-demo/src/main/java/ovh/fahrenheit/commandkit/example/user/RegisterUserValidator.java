package ovh.fahrenheit.commandkit.example.user;

import lombok.extern.slf4j.Slf4j;
import ovh.fahrenheit.commandkit.core.CommandValidator;
import ovh.fahrenheit.commandkit.example.user.command.RegisterUserCommand;

@Slf4j
public final class RegisterUserValidator implements CommandValidator<RegisterUserCommand> {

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
