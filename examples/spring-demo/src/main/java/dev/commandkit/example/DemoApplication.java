package dev.commandkit.example;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.commandkit.core.Command;
import dev.commandkit.core.CommandExecutionStore;
import dev.commandkit.core.CommandHandler;
import dev.commandkit.core.CommandReceipt;
import dev.commandkit.core.CommandSubmission;
import dev.commandkit.core.IdempotencyConflictException;
import dev.commandkit.core.IdempotencyKey;
import dev.commandkit.core.IdempotentCommandGateway;
import dev.commandkit.spring.CommandController;
import dev.commandkit.spring.CommandDecoder;
import dev.commandkit.spring.CommandHandlerScanner;
import dev.commandkit.spring.CommandTypeRegistry;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

@SpringBootApplication
public class DemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }

    @Bean
    static CommandHandlerScanner commandHandlers() {
        return new CommandHandlerScanner();
    }

    @Bean
    GreetingApplicationService greetings() {
        return new GreetingApplicationService();
    }

    @Bean
    CommandDecoder<Greeting> commandDecoder(ObjectMapper mapper) {
        return new CommandDecoder<>(mapper, new CommandTypeRegistry<>(Map.of("Greet", Greet.class)));
    }

    @Bean
    CommandExecutionStore<Greeting> commandExecutions() {
        return new DemoExecutionStore();
    }

    @Bean
    IdempotentCommandGateway<Greeting> gateway(CommandHandlerScanner handlers,
                                              CommandExecutionStore<Greeting> executions) {
        return new IdempotentCommandGateway<>(handlers, executions, Clock.systemUTC());
    }

    @Bean
    CommandController<Greeting> commandController(CommandDecoder<Greeting> decoder,
                                                  IdempotentCommandGateway<Greeting> gateway) {
        return new CommandController<>(decoder, gateway);
    }

    public record Greet(@NotBlank String name) implements Command<Greeting> {
    }

    public record Greeting(String text) {
    }

    public static class GreetingApplicationService {

        @CommandHandler(Greet.class)
        public Greeting handle(Greet command) {
            return new Greeting("Hello, " + command.name() + "!");
        }
    }

    @RestControllerAdvice
    public static class CommandErrorAdvice {

        @ExceptionHandler(IdempotencyConflictException.class)
        @ResponseStatus(HttpStatus.CONFLICT)
        public void conflict() {
        }

        @ExceptionHandler(jakarta.validation.ConstraintViolationException.class)
        @ResponseStatus(HttpStatus.BAD_REQUEST)
        public void invalidCommand() {
        }
    }

    /**
     * Single-process demonstration only; entries disappear when the application stops.
     * Production adapters must atomically commit the receipt and business writes in a database.
     */
    static class DemoExecutionStore implements CommandExecutionStore<Greeting> {

        private final Map<IdempotencyKey, Entry> entries = new HashMap<>();

        @Override
        public synchronized CommandReceipt execute(CommandSubmission<Greeting> submission, CommandReceipt candidate,
                                                    Supplier<Greeting> handler) {
            var previous = entries.get(submission.idempotencyKey());

            if (previous != null) {
                if (!previous.submission().type().equals(submission.type())
                        || !previous.submission().payload().equals(submission.payload())) {
                    throw new IdempotencyConflictException();
                }

                return previous.receipt();
            }

            var result = handler.get();

            entries.put(submission.idempotencyKey(), new Entry(submission, candidate, result));

            return candidate;
        }

        private record Entry(CommandSubmission<Greeting> submission, CommandReceipt receipt, Greeting result) {
        }
    }
}
