package ovh.fahrenheit.commandkit.core;

import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class CommandDispatcherTest {
    @Test
    void typedHandlersReturnBusinessResultsWithoutTechnicalReceipts() {
        // Arrange
        var dispatcher = CommandDispatcher.builder()
                .register(ExampleCommand.class, command -> command.content())
                .build();

        // Act & Assert
        assertThat(dispatcher.dispatch(new ExampleCommand("Hello"))).isEqualTo("Hello");
    }

    @Test
    void duplicateRegistrationIsRejected() {
        // Arrange
        var builder = CommandDispatcher.builder().register(ExampleCommand.class, ExampleCommand::content);

        // Act & Assert
        assertThatThrownBy(() -> builder.register(ExampleCommand.class, ExampleCommand::content))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate command handler");
    }

    @Test
    void registryIsAnImmutableSnapshot() {
        // Arrange
        var builder = CommandDispatcher.builder();

        var empty = builder.build();

        // Act
        builder.register(ExampleCommand.class, ExampleCommand::content);

        // Act & Assert
        assertThatThrownBy(() -> empty.dispatch(new ExampleCommand("Hello")))
                .isInstanceOf(CommandHandlerNotFoundException.class)
                .hasMessage("No handler found for command " + ExampleCommand.class.getName());
        assertThat(builder.build().dispatch(new ExampleCommand("Hello"))).isEqualTo("Hello");
    }

    @Test
    void applicationExceptionIsNotWrapped() {
        // Arrange
        var failure = new IllegalStateException("Application failure");

        var dispatcher = CommandDispatcher.builder().register(ExampleCommand.class, command -> {
            throw failure;
        }).build();

        // Act & Assert
        assertThatThrownBy(() -> dispatcher.dispatch(new ExampleCommand("Hello"))).isSameAs(failure);
    }

    public record ExampleCommand(String content) implements Command<String> {
    }
}
