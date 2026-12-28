package ovh.fahrenheit.commandkit.modular.order.domain;

import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

public final class OrderService {

    private final Predicate<UserId> userExists;

    public OrderService(Predicate<UserId> userExists) {
        this.userExists = userExists;
    }

    public Optional<Order> create(UserId userId) {
        if (!userExists.test(userId)) {
            return Optional.empty();
        }

        return Optional.of(new Order(new OrderId(UUID.randomUUID()), userId));
    }
}
