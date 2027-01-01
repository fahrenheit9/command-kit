package ovh.fahrenheit.writ.modular.user.domain;

import org.springframework.modulith.NamedInterface;

import java.util.UUID;

@NamedInterface("identity")
public record UserId(UUID value) {
}
