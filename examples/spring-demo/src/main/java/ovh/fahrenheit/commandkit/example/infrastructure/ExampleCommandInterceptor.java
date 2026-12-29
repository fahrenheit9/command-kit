package ovh.fahrenheit.commandkit.example.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandChain;
import ovh.fahrenheit.commandkit.core.CommandInterceptor;

public final class ExampleCommandInterceptor implements CommandInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ExampleCommandInterceptor.class);

    @Override
    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
        log.info("Dispatching command type={}", command.getClass().getSimpleName());

        return chain.proceed();
    }
}
