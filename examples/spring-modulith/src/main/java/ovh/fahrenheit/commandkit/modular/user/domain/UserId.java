package ovh.fahrenheit.commandkit.modular.user.domain;

import org.springframework.modulith.NamedInterface;

import java.util.UUID;

@NamedInterface("identity")
public record UserId(UUID value) {
}
