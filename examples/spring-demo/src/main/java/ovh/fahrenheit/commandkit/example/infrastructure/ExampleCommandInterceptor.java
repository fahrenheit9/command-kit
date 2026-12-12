package ovh.fahrenheit.commandkit.example.infrastructure;

import lombok.extern.slf4j.Slf4j;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandChain;
import ovh.fahrenheit.commandkit.core.CommandInterceptor;

@Slf4j
public final class ExampleCommandInterceptor implements CommandInterceptor {

    @Override
    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
        log.info("Dispatching command type={}", command.getClass().getSimpleName());

        return chain.proceed();
    }
}
