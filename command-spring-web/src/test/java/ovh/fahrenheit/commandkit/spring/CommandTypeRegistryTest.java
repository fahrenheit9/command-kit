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

    @Test
    void existingMapNamesKeepSeparateReplayIdentities() {
        // Arrange
        var registry = new CommandTypeRegistry(Map.of("create", Create.class, "create.v1", Create.class));

        // Act & Assert
        assertThat(registry.registration("create").canonicalName()).isEqualTo("create");
        assertThat(registry.registration("create.v1").canonicalName()).isEqualTo("create.v1");
    }

    @Test
    void registryExposesOnlyAnImmutableSnapshotOfExplicitNames() {
        // Arrange
        var builder = CommandTypeRegistry.builder().versioned("create", 1, Create.class, "create");

        // Act
        var registry = builder.build();
        builder.register("delete", Delete.class);

        // Assert
        assertThat(registry.registrations()).containsOnlyKeys("create", "create.v1");
        assertThat(registry.registration("create")).isSameAs(registry.registration("create.v1"));
        assertThat(registry.resolve("create")).isEqualTo(Create.class);

        // Act & Assert
        assertThatThrownBy(() -> registry.registrations().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsCollisionsAcrossNamesAndAliasesWithoutPartialRegistration() {
        // Arrange
        var builder = CommandTypeRegistry.builder().versioned("create", 1, Create.class, "legacy");

        // Act & Assert
        assertThatThrownBy(() -> builder.register("legacy", Delete.class)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.register("other", Delete.class, "create.v1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.register("other", Create.class, "new", "legacy"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.register("other", Create.class, "same", "same"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.register("other", Create.class, "other"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.register("other", Create.class, " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.versioned("create", 0, Create.class))
                .isInstanceOf(IllegalArgumentException.class);

        // Assert
        assertThat(builder.build().registrations()).containsOnlyKeys("create.v1", "legacy");
    }

    interface AbstractCommand extends Command<Void> {
    }

    record Create() implements Command<String> {
    }

    record Delete() implements Command<Void> {
    }
}
