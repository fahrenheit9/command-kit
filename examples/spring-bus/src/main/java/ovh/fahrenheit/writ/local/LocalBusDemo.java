package ovh.fahrenheit.writ.local;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.stereotype.Service;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.core.CommandBus;
import ovh.fahrenheit.writ.core.CommandHandler;

@SpringBootApplication
public class LocalBusDemo {

    public static void main(String[] args) {
        try (var context = SpringApplication.run(LocalBusDemo.class, args)) {
            var bus = context.getBean(CommandBus.class);

            String greeting = bus.dispatch(new Greet("Ada"));
            System.out.println(greeting);
        }
    }

    public record Greet(@NotBlank String name) implements Command<String> {
    }

    @Service
    public static class GreetingApplicationService {

        @CommandHandler
        public String handle(Greet command) {
            return "Hello, " + command.name() + "!";
        }
    }
}
