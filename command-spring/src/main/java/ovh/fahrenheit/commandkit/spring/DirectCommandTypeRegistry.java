package ovh.fahrenheit.commandkit.spring;

import ovh.fahrenheit.commandkit.core.Command;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Explicit registrations for commands exposed over HTTP. */
public final class DirectCommandTypeRegistry {
    private final Map<String, Class<? extends Command<?>>> commandTypes;

    public DirectCommandTypeRegistry(Map<String, Class<? extends Command<?>>> commandTypes) {
        this.commandTypes = Map.copyOf(commandTypes);
    }

    public Class<? extends Command<?>> resolve(String type) {
        if (type == null || !commandTypes.containsKey(type)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown command type");
        }
        return commandTypes.get(type);
    }
}
