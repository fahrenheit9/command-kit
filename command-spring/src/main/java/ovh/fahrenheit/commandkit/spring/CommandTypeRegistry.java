package ovh.fahrenheit.commandkit.spring;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ovh.fahrenheit.commandkit.core.Command;

import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Map;

/**
 * Maps external command type names to their Java business command classes.
 *
 * <p>Copies registrations at construction so the mapping remains immutable.
 * Unknown type names are rejected during resolution.
 */
public final class CommandTypeRegistry {

    private final Map<String, Class<? extends Command<?>>> commandTypes;

    public CommandTypeRegistry(Map<String, Class<? extends Command<?>>> commandTypes) {
        for (var entry : commandTypes.entrySet()) {
            if (entry.getKey().isBlank() || !Command.class.isAssignableFrom(entry.getValue())
                    || Modifier.isAbstract(entry.getValue().getModifiers())) {
                throw new IllegalArgumentException("Invalid command type registration: " + entry.getKey());
            }
        }

        this.commandTypes = Map.copyOf(commandTypes);
    }

    Collection<Class<? extends Command<?>>> commandClasses() {
        return commandTypes.values();
    }

    public Class<? extends Command<?>> resolve(String type) {
        var commandClass = type == null ? null : commandTypes.get(type);

        if (commandClass == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown command type");
        }

        return commandClass;
    }
}
