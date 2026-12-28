package ovh.fahrenheit.commandkit.modular.order.application;

import ovh.fahrenheit.commandkit.modular.order.domain.Order;

public interface OrderRepository {

    void saveWithOutbox(Order order);
}
