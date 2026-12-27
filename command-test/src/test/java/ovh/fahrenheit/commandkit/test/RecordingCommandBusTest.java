package ovh.fahrenheit.commandkit.test;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.Command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecordingCommandBusTest {

    record Read(String value) implements Command<String> {
    }

    record Clear() implements Command<Void> {
    }

    @Test
    void recordsSuccessfulAndFailedAttempts() {
        // Arrange
        var bus = new RecordingCommandBus();
        bus.when(Read.class).thenReturn("result");
        bus.when(Clear.class).thenReturn(null);

        // Act
        var result = bus.dispatch(new Read("input"));

        // Assert
        assertThat(result).isEqualTo("result");
        bus.assertDispatched(new Read("input"));
        bus.assertNotDispatched(Clear.class);

        // Act & Assert
        assertThat(bus.dispatch(new Clear())).isNull();

        // Arrange
        var failure = new IllegalStateException();
        bus.when(Clear.class).thenThrow(failure);

        // Act & Assert
        assertThatThrownBy(() -> bus.dispatch(new Clear())).isSameAs(failure);

        // Assert
        bus.assertDispatchCount(3);
    }

    @Test
    void failsLoudlyWithoutIncludingPayloads() {
        // Arrange
        var bus = new RecordingCommandBus();

        // Act & Assert
        assertThatThrownBy(() -> bus.dispatch(new Read("private")))
                .isInstanceOf(AssertionError.class).hasMessageNotContaining("private");
        assertThatThrownBy(() -> bus.assertDispatched(new Read("secret")))
                .isInstanceOf(AssertionError.class).hasMessageNotContaining("secret").hasMessageNotContaining("private");
        assertThatThrownBy(() -> bus.assertNotDispatched(Read.class))
                .isInstanceOf(AssertionError.class).hasMessageNotContaining("private");
        assertThatThrownBy(() -> bus.assertDispatchCount(0)).isInstanceOf(AssertionError.class);
    }
}
