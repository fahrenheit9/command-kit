package ovh.fahrenheit.commandkit.example.user.command;

import jakarta.validation.constraints.NotNull;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.example.user.UserId;

public record DeleteUserCommand(@NotNull UserId id) implements Command<Void> {
}
