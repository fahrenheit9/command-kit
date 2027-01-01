package ovh.fahrenheit.writ.example.user.command;

import jakarta.validation.constraints.NotNull;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.example.user.UserId;

public record DeleteUserCommand(@NotNull UserId id) implements Command<Void> {
}
