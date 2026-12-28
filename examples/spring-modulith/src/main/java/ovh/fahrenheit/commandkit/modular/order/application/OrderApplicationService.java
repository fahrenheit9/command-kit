package ovh.fahrenheit.commandkit.modular.order.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import ovh.fahrenheit.commandkit.modular.order.domain.OrderId;
import ovh.fahrenheit.commandkit.modular.order.domain.OrderService;

@Service
public class OrderApplicationService {

    private final OrderService service;

    private final OrderRepository orders;

    OrderApplicationService(OrderService service, OrderRepository orders) {
        this.service = service;
        this.orders = orders;
    }

    @CommandHandler
    @Transactional
    public OrderId handle(CreateOrderCommand command) {
        var order = service.create(command.userId())
                .orElseThrow(() -> new CommandValidationException("Unknown user"));

        orders.saveWithOutbox(order);

        return order.id();
    }
}
