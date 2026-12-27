package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.Command;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandTypeRegistryTest {

    @Test
    void mixedResultTypesUseAnImmutableSnapshot() {
        // Arrange
        var types = new HashMap<String, Class<? extends Command<?>>>();
        types.put("create", Create.class);
        types.put("delete", Delete.class);

        // Act
        var registry = new CommandTypeRegistry(types);
        types.clear();

        // Act & Assert
        assertThat(registry.resolve("create")).isEqualTo(Create.class);
        assertThat(registry.resolve("delete")).isEqualTo(Delete.class);
    }

    @Test
    void blankNamesAreRejectedAtRegistration() {
        // Act & Assert
        assertThatThrownBy(() -> new CommandTypeRegistry(Map.of(" ", Delete.class)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAbstractPayloadsEvenWithCustomRouting() {
        // Act & Assert
        assertThatThrownBy(() -> new CommandTypeRegistry(Map.of("abstract", AbstractCommand.class)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    interface AbstractCommand extends Command<Void> {
    }

    record Create() implements Command<String> {
    }

    record Delete() implements Command<Void> {
    }
}
