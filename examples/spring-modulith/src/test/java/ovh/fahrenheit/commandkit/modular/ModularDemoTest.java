package ovh.fahrenheit.commandkit.modular;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.core.ApplicationModules;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import ovh.fahrenheit.commandkit.modular.order.application.CreateOrderCommand;
import ovh.fahrenheit.commandkit.modular.order.domain.OrderId;
import ovh.fahrenheit.commandkit.modular.user.application.CreateUserCommand;
import ovh.fahrenheit.commandkit.modular.user.application.query.UserQueryService;
import ovh.fahrenheit.commandkit.modular.user.application.query.UserView;
import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class ModularDemoTest {

    @Autowired
    CommandBus bus;

    @Autowired
    UserQueryService users;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void reset() {
        jdbc.sql("delete from order_outbox").update();
        jdbc.sql("delete from purchase_orders").update();
        jdbc.sql("delete from app_users").update();
    }

    @Test
    void verifiesBothModuleBoundaries() {
        // Arrange
        var modules = ApplicationModules.of(ModularDemo.class);

        // Act & Assert
        assertThat(modules.getModuleByName("user")).isPresent();
        assertThat(modules.getModuleByName("order")).isPresent();
        modules.verify();
    }

    @Test
    void dispatchesToInternalServicesAndReadsThroughThePublicQueryContract() {
        // Arrange
        var command = new CreateUserCommand("Ada");

        // Act
        UserId id = bus.dispatch(command);
        var user = users.findById(id);
        OrderId order = bus.dispatch(new CreateOrderCommand(id));

        // Assert
        assertThat(user).contains(new UserView(id, "Ada"));
        assertThat(jdbc.sql("select user_id from purchase_orders where id = ?")
                .param(order.value()).query(UUID.class).single()).isEqualTo(id.value());
        assertThat(jdbc.sql("select event_type from order_outbox where order_id = ?")
                .param(order.value()).query(String.class).list()).containsExactly("OrderCreated");
    }

    @Test
    void rejectsUnknownUsersBeforeWritingAnOrder() {
        // Arrange
        var command = new CreateOrderCommand(new UserId(UUID.randomUUID()));

        // Act & Assert
        assertThatThrownBy(() -> bus.dispatch(command)).isInstanceOf(CommandValidationException.class);

        // Assert
        assertThat(jdbc.sql("select count(*) from purchase_orders").query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from order_outbox").query(Integer.class).single()).isZero();
    }

    @Test
    void rollsBackTheOrderWhenTheOutboxInsertFails() {
        // Arrange
        var id = bus.dispatch(new CreateUserCommand("Ada"));
        jdbc.sql("alter table order_outbox add constraint reject_event check (event_type <> 'OrderCreated')").update();

        try {
            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(new CreateOrderCommand(id)))
                    .isInstanceOf(DataIntegrityViolationException.class);

            // Assert
            assertThat(jdbc.sql("select count(*) from purchase_orders").query(Integer.class).single()).isZero();
            assertThat(jdbc.sql("select count(*) from order_outbox").query(Integer.class).single()).isZero();
            assertThat(users.findById(id)).isPresent();
        } finally {
            jdbc.sql("alter table order_outbox drop constraint reject_event").update();
        }
    }
}