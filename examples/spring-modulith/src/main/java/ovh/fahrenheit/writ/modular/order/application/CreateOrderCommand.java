package ovh.fahrenheit.writ.modular.order.application;

import jakarta.validation.constraints.NotNull;
import org.springframework.modulith.NamedInterface;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.modular.order.domain.OrderId;
import ovh.fahrenheit.writ.modular.user.domain.UserId;

@NamedInterface("commands")
public record CreateOrderCommand(@NotNull UserId userId) implements Command<OrderId> {
}
