package ovh.fahrenheit.commandkit.modular.order.domain;

import org.springframework.modulith.NamedInterface;

import java.util.UUID;

@NamedInterface("identity")
public record OrderId(UUID value) {
}
