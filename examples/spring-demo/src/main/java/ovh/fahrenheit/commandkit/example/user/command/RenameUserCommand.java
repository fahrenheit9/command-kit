package ovh.fahrenheit.commandkit.example.user.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.example.user.UserId;

public record RenameUserCommand(@NotNull UserId id, @NotBlank String name) implements Command<Void> {
}
