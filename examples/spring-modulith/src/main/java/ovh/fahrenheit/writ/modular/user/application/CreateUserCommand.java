package ovh.fahrenheit.writ.modular.user.application;

import jakarta.validation.constraints.NotBlank;
import org.springframework.modulith.NamedInterface;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.modular.user.domain.UserId;

@NamedInterface("commands")
public record CreateUserCommand(@NotBlank String name) implements Command<UserId> {
}
