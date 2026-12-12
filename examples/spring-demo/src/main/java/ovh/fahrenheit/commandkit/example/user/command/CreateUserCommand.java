package ovh.fahrenheit.commandkit.example.user.command;

import jakarta.validation.constraints.NotBlank;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.example.user.UserId;

public record CreateUserCommand(@NotBlank String name) implements Command<UserId> {
}
