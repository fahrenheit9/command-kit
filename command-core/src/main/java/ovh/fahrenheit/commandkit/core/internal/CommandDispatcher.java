package ovh.fahrenheit.commandkit.core.internal;

import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandHandlerNotFoundException;
import ovh.fahrenheit.commandkit.core.ContextualCommandBus;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** Dispatches commands by exact runtime class using an immutable registry. */
public final class CommandDispatcher extends ContextualCommandBus {
    private final Map<Class<?>, Function<Command<?>, ?>> handlers;

    public static Builder builder() {
        return new Builder();
    }

    @Override
    protected <R> R dispatchInContext(Command<R> command) {
        Objects.requireNonNull(command, "Command is required");

        var handler = handlers.get(command.getClass());
        if (handler == null) {
            throw new CommandHandlerNotFoundException(command.getClass());
        }

        // Builder registration ties each command class to its declared result type.
        @SuppressWarnings("unchecked")
        R result = (R) handler.apply(command);
        return result;
    }

    public static final class Builder {
        private final Map<Class<?>, Function<Command<?>, ?>> handlers = new HashMap<>();

        public <R, C extends Command<R>> Builder register(Class<C> commandClass, Function<? super C, R> handler) {
            Objects.requireNonNull(commandClass, "Command class is required");
            Objects.requireNonNull(handler, "Command handler is required");

            if (handlers.putIfAbsent(commandClass, command -> handler.apply(commandClass.cast(command))) != null) {
                throw new IllegalArgumentException("Duplicate command handler: " + commandClass.getName());
            }
            return this;
        }

        public CommandDispatcher build() {
            return new CommandDispatcher(handlers);
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private CommandDispatcher(Map<Class<?>, Function<Command<?>, ?>> handlers) {
        this.handlers = Map.copyOf(handlers);
    }
}
