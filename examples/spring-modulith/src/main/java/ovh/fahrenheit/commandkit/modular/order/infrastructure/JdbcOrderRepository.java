package ovh.fahrenheit.commandkit.modular.order.infrastructure;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ovh.fahrenheit.commandkit.modular.order.application.OrderRepository;
import ovh.fahrenheit.commandkit.modular.order.domain.Order;

import java.util.UUID;

@Repository
class JdbcOrderRepository implements OrderRepository {

    private final JdbcClient jdbc;

    JdbcOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void saveWithOutbox(Order order) {
        jdbc.sql("insert into purchase_orders (id, user_id) values (?, ?)")
                .params(order.id().value(), order.userId().value())
                .update();

        jdbc.sql("insert into order_outbox (event_id, order_id, event_type) values (?, ?, 'OrderCreated')")
                .params(UUID.randomUUID(), order.id().value())
                .update();
    }
}
