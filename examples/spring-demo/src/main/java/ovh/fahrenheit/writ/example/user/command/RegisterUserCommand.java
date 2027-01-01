package ovh.fahrenheit.writ.example.user.command;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.example.user.UserId;

import java.util.Locale;

public record RegisterUserCommand(@NotBlank String name, @NotBlank @Email String email) implements Command<UserId> {

    public RegisterUserCommand {
        if (email != null) {
            email = email.strip().toLowerCase(Locale.ROOT);
        }
    }
}
