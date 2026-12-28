package ovh.fahrenheit.commandkit.modular.order.application;

import jakarta.validation.constraints.NotNull;
import org.springframework.modulith.NamedInterface;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.modular.order.domain.OrderId;
import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

@NamedInterface("commands")
public record CreateOrderCommand(@NotNull UserId userId) implements Command<OrderId> {
}
