package ovh.fahrenheit.commandkit.spring;

import ovh.fahrenheit.commandkit.core.Command;

import java.util.Map;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Explicit registrations for commands exposed over HTTP and their access policies. */
public final class DirectCommandTypeRegistry {
    private final Map<String, Entry> commandTypes;

    public DirectCommandTypeRegistry(Map<String, Entry> commandTypes) {
        this.commandTypes = Map.copyOf(commandTypes);
    }

    public Entry resolve(String type) {
        if (type == null || !commandTypes.containsKey(type)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown command type");
        }
        return commandTypes.get(type);
    }

    public record Entry(Class<? extends Command<?>> commandType, Access access) {
        public Entry {
            Objects.requireNonNull(commandType, "Command type is required");
            Objects.requireNonNull(access, "Access policy is required");
        }
    }

    public enum Access {
        PUBLIC,
        AUTHENTICATED
    }
}
