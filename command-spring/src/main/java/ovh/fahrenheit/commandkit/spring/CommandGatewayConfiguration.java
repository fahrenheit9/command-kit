package ovh.fahrenheit.commandkit.spring;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;

import java.time.Clock;
import java.util.Locale;

/** Shared gateway defaults for explicit MVC configuration and the Boot starter. */
public final class CommandGatewayConfiguration {

    @Bean
    CommandGateway commandGateway(CommandBus commands, ObjectProvider<CommandExecutionStore> stores,
                                  Environment environment) {
        var store = stores.getIfAvailable();
        var policy = environment.getProperty("commandkit.idempotency.policy");

        if (policy == null) {
            return new CommandGateway(commands, store, Clock.systemUTC());
        }

        return new CommandGateway(commands, store, Clock.systemUTC(),
                IdempotencyPolicy.valueOf(policy.strip().toUpperCase(Locale.ROOT)));
    }
}
