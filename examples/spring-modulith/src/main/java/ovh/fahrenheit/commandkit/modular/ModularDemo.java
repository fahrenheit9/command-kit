package ovh.fahrenheit.commandkit.modular;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.modular.order.application.CreateOrderCommand;
import ovh.fahrenheit.commandkit.modular.order.domain.OrderId;
import ovh.fahrenheit.commandkit.modular.user.application.CreateUserCommand;
import ovh.fahrenheit.commandkit.modular.user.application.query.UserQueryService;
import ovh.fahrenheit.commandkit.modular.user.application.query.UserView;
import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

@SpringBootApplication
public class ModularDemo {

    public static void main(String[] args) {
        try (var context = SpringApplication.run(ModularDemo.class, args)) {
            var bus = context.getBean(CommandBus.class);
            var users = context.getBean(UserQueryService.class);

            UserId id = bus.dispatch(new CreateUserCommand("Ada"));
            UserView user = users.findById(id).orElseThrow();
            OrderId order = bus.dispatch(new CreateOrderCommand(id));

            System.out.println("Created order " + order.value() + " for " + user.name());
        }
    }
}