package ovh.fahrenheit.writ.example.user.command;

import jakarta.validation.constraints.NotBlank;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.example.user.UserId;

public record CreateUserCommand(@NotBlank String name) implements Command<UserId> {
}
