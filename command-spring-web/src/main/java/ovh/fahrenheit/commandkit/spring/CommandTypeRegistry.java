package ovh.fahrenheit.commandkit.spring;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ovh.fahrenheit.commandkit.core.Command;

import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** Immutable allowlist of exact public names. Versions never fall back to another registration. */
public final class CommandTypeRegistry {

    private final Map<String, Registration> registrations;

    /** Each map key retains its own replay identity, even when two keys use the same class. */
    public CommandTypeRegistry(Map<String, Class<? extends Command<?>>> commandTypes) {
        var builder = builder();
        commandTypes.forEach(builder::register);
        registrations = Map.copyOf(builder.entries);
    }

    private CommandTypeRegistry(Builder builder) {
        registrations = Map.copyOf(builder.entries);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** All accepted wire names, including aliases, mapped to their canonical contract. */
    public Map<String, Registration> registrations() {
        return registrations;
    }

    public Class<? extends Command<?>> resolve(String type) {
        return registration(type).commandClass();
    }

    Registration registration(String type) {
        var registration = type == null ? null : registrations.get(type);
        if (registration == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown command type");
        }

        return registration;
    }

    Collection<Class<? extends Command<?>>> commandClasses() {
        return registrations.values().stream().map(Registration::commandClass).toList();
    }

    /** The canonical name is used for submissions, receipts and replay comparison. */
    public record Registration(String canonicalName, Class<? extends Command<?>> commandClass) {
    }

    public static final class Builder {

        private final Map<String, Registration> entries = new HashMap<>();

        private Builder() {
        }

        /** Register a canonical name and optional exact aliases in one operation. */
        public Builder register(String name, Class<? extends Command<?>> commandClass, String... aliases) {
            if (name == null || name.isBlank() || commandClass == null
                    || !Command.class.isAssignableFrom(commandClass) || Modifier.isAbstract(commandClass.getModifiers())) {
                throw new IllegalArgumentException("Invalid command type registration: " + name);
            }

            var registration = new Registration(name, commandClass);
            var additions = new HashMap<String, Registration>();
            additions.put(name, registration);
            for (var alias : aliases) {
                if (alias == null || alias.isBlank() || additions.putIfAbsent(alias, registration) != null) {
                    throw new IllegalArgumentException("Invalid or duplicate command alias: " + alias);
                }
            }

            for (var candidate : additions.keySet()) {
                if (entries.containsKey(candidate)) {
                    throw new IllegalArgumentException("Duplicate public command name: " + candidate);
                }
            }

            entries.putAll(additions);
            return this;
        }

        /** Register the exact name {@code name.vN} for a positive version N. Aliases are used verbatim. */
        public Builder versioned(String name, int version, Class<? extends Command<?>> commandClass, String... aliases) {
            if (name == null || name.isBlank() || version < 1) {
                throw new IllegalArgumentException("Expected a non-blank command name and a positive version");
            }

            return register(name + ".v" + version, commandClass, aliases);
        }

        public CommandTypeRegistry build() {
            return new CommandTypeRegistry(this);
        }
    }
}
