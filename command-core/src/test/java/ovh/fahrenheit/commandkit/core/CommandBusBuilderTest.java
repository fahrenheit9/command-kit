package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandBusBuilderTest {

    @Test
    void typedAndVoidHandlersShareOnePipeline() {
        // Setup
        var events = new ArrayList<String>();
        var bus = CommandBus.builder()
                .register(Greet.class, Greet::name)
                .registerVoid(Print.class, command -> events.add(command.message()))
                .interceptor(new CommandInterceptor() {
                    @Override
                    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                        events.add(command.getClass().getSimpleName());

                        return chain.proceed();
                    }
                })
                .validator(Greet.class, command -> events.add("validate"))
                .build();

        // Exercise
        String message = bus.dispatch(new Greet("Ada"));
        Void result = bus.dispatch(new Print(message));

        // Verify
        assertThat(result).isNull();
        assertThat(events).containsExactly("Greet", "validate", "Print", "Ada");
    }

    @Test
    void duplicateHandlersAreRejected() {
        // Setup
        var builder = CommandBus.builder().register(Greet.class, Greet::name);

        // Exercise & Verify
        assertThatThrownBy(() -> builder.register(Greet.class, Greet::name))
                .isInstanceOf(IllegalArgumentException.class);
    }

    record Greet(String name) implements Command<String> {
    }

    record Print(String message) implements Command<Void> {
    }
}
