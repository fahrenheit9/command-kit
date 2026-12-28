package ovh.fahrenheit.commandkit.modular.user.application;

import jakarta.validation.constraints.NotBlank;
import org.springframework.modulith.NamedInterface;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

@NamedInterface("commands")
public record CreateUserCommand(@NotBlank String name) implements Command<UserId> {
}
