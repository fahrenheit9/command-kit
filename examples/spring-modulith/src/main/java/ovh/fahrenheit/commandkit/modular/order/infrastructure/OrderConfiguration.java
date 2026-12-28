package ovh.fahrenheit.commandkit.modular.order.infrastructure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ovh.fahrenheit.commandkit.modular.order.domain.OrderService;
import ovh.fahrenheit.commandkit.modular.user.application.query.UserQueryService;

@Configuration(proxyBeanMethods = false)
class OrderConfiguration {

    @Bean
    OrderService orderService(UserQueryService users) {
        return new OrderService(id -> users.findById(id).isPresent());
    }
}
