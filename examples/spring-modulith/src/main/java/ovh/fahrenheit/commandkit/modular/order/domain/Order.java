package ovh.fahrenheit.commandkit.modular.order.domain;

import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

public record Order(OrderId id, UserId userId) {
}
