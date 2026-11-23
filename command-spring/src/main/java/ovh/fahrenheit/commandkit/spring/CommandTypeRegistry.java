package ovh.fahrenheit.commandkit.spring;

import ovh.fahrenheit.commandkit.core.Command;

import java.util.Map;

/**
 * Maps external command type names to their Java business command classes.
 *
 * <p>Copies registrations at construction so the mapping remains immutable.
 * Unknown type names are rejected during resolution.
 */
public class CommandTypeRegistry<R> {
    private final Map<String, Class<? extends Command<R>>> commandTypes;

    public CommandTypeRegistry(Map<String, Class<? extends Command<R>>> commandTypes) {
        for (var entry : commandTypes.entrySet()) {
            if (entry.getKey().isBlank() || !Command.class.isAssignableFrom(entry.getValue())) {
                throw new IllegalArgumentException("Invalid command type registration: " + entry.getKey());
            }
        }

        this.commandTypes = Map.copyOf(commandTypes);
    }

    public Class<? extends Command<R>> resolve(String type) {
        var commandClass = commandTypes.get(type);

        if (commandClass == null) {
            throw new IllegalArgumentException("Unknown command type: " + type);
        }

        return commandClass;
    }
}
