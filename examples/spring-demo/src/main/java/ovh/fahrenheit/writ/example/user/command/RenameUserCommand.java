package ovh.fahrenheit.writ.example.user.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.example.user.UserId;

public record RenameUserCommand(@NotNull UserId id, @NotBlank String name) implements Command<Void> {
}
