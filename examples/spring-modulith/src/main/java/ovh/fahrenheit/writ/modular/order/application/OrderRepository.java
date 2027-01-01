package ovh.fahrenheit.writ.modular.order.application;

import ovh.fahrenheit.writ.modular.order.domain.Order;

public interface OrderRepository {

    void saveWithOutbox(Order order);
}
