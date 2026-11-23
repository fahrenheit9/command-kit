package ovh.fahrenheit.commandkit.spring;

import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandChain;
import ovh.fahrenheit.commandkit.core.CommandInterceptor;

import lombok.extern.log4j.Log4j2;

/**
 * Logs execution outcomes without logging command payloads or business results.
 *
 * <p>Register as a Spring bean to enable it. Override {@code supports} to restrict
 * logging to selected command types. Replay attempts do not invoke this interceptor.
 *
 */
@Log4j2
public class CommandLoggingInterceptor implements CommandInterceptor {

    @Override
    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
        var commandType = command.getClass().getName();

        log.debug("Executing command type={}", commandType);

        try {
            var result = chain.proceed();

            log.debug("Command handler completed type={}", commandType);

            return result;
        } catch (RuntimeException | Error exception) {
            log.warn("Command execution failed type={} exceptionType={}",
                    commandType, exception.getClass().getName());
            throw exception;
        }
    }
}
