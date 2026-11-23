package ovh.fahrenheit.commandkit.core;

import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class CommandDispatcherTest {
    @Test
    void typedHandlersReturnBusinessResultsWithoutTechnicalReceipts() {
        var dispatcher = CommandDispatcher.builder()
                .register(ExampleCommand.class, command -> command.content())
                .build();

        assertThat(dispatcher.dispatch(new ExampleCommand("Hello"))).isEqualTo("Hello");
    }

    @Test
    void duplicateRegistrationIsRejected() {
        var builder = CommandDispatcher.builder().register(ExampleCommand.class, ExampleCommand::content);

        assertThatThrownBy(() -> builder.register(ExampleCommand.class, ExampleCommand::content))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate command handler");
    }

    @Test
    void registryIsAnImmutableSnapshot() {
        var builder = CommandDispatcher.builder();

        var empty = builder.build();

        builder.register(ExampleCommand.class, ExampleCommand::content);

        assertThatThrownBy(() -> empty.dispatch(new ExampleCommand("Hello")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(builder.build().dispatch(new ExampleCommand("Hello"))).isEqualTo("Hello");
    }

    @Test
    void applicationExceptionIsNotWrapped() {
        var failure = new IllegalStateException("Application failure");

        var dispatcher = CommandDispatcher.builder().register(ExampleCommand.class, command -> {
            throw failure;
        }).build();

        assertThatThrownBy(() -> dispatcher.dispatch(new ExampleCommand("Hello"))).isSameAs(failure);
    }

    public record ExampleCommand(String content) implements Command<String> {
    }
}
