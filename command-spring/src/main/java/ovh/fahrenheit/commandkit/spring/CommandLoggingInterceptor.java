package ovh.fahrenheit.commandkit.spring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandChain;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandInterceptor;

/** Logs one outcome per execution. Replays bypass this interceptor. */
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class CommandLoggingInterceptor implements CommandInterceptor {

    private static final Logger log = LoggerFactory.getLogger(CommandLoggingInterceptor.class);

    @Override
    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
        var context = CommandContext.current();
        var correlation = context.map(value -> value.correlationId().toString()).orElse("unavailable");
        var previous = MDC.get("correlationId");
        var start = System.nanoTime();
        Throwable failure = null;
        try {
            MDC.put("correlationId", correlation);

            return chain.proceed();
        } catch (RuntimeException | Error exception) {
            failure = exception;
            throw exception;
        } finally {
            try {
                var entry = failure == null ? log.atDebug() : log.atWarn();
                if (failure != null) {
                    entry.addKeyValue("exceptionType", failure.getClass().getName());
                }
                entry.addKeyValue("commandType", command.getClass().getName())
                        .addKeyValue("durationNanos", System.nanoTime() - start)
                        .addKeyValue("outcome", failure == null ? "success" : "failure")
                        .addKeyValue("correlationId", correlation)
                        .log("Command execution");
            } finally {
                if (previous == null) {
                    MDC.remove("correlationId");
                } else {
                    MDC.put("correlationId", previous);
                }
            }
        }
    }
}
