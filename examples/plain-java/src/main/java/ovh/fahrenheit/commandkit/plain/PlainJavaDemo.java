package ovh.fahrenheit.commandkit.plain;

import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandValidationException;

public class PlainJavaDemo {

    public static void main(String[] args) {
        var greetings = new GreetingApplicationService();

        var bus = CommandBus.builder()
                .register(Greet.class, greetings::greet)
                .registerVoid(PrintGreeting.class, greetings::print)
                .validator(Greet.class, command -> {
                    if (command.name().isBlank()) {
                        throw new CommandValidationException("Name is required");
                    }
                })
                .build();

        String message = bus.dispatch(new Greet("Ada"));
        bus.dispatch(new PrintGreeting(message));
    }

    record Greet(String name) implements Command<String> {
    }

    record PrintGreeting(String message) implements Command<Void> {
    }

    static class GreetingApplicationService {

        public String greet(Greet command) {
            return "Hello, " + command.name() + "!";
        }

        public void print(PrintGreeting command) {
            System.out.println(command.message());
        }
    }
}
