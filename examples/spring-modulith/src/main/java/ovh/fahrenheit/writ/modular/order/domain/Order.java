package ovh.fahrenheit.writ.modular.order.domain;

import ovh.fahrenheit.writ.modular.user.domain.UserId;

public record Order(OrderId id, UserId userId) {
}
