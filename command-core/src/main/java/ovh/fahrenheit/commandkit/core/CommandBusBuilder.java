package ovh.fahrenheit.commandkit.core;

import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/** Builds immutable buses from explicit, type-safe registrations in plain Java. */
public final class CommandBusBuilder {

    private final CommandDispatcher.Builder handlers = CommandDispatcher.builder();

    private final List<CommandInterceptor> interceptors = new ArrayList<>();

    private final List<CommandValidator<?>> validators = new ArrayList<>();

    private CommandMetadataProvider metadataProvider;

    CommandBusBuilder() {
    }

    /**
     * Registers one handler per exact class. Duplicate classes cause IllegalArgumentException.
     */
    public <R, C extends Command<R>> CommandBusBuilder register(Class<C> type, Function<? super C, R> handler) {
        handlers.register(type, handler);

        return this;
    }

    /**
     * Adapts a consumer to a handler returning null for a void command.
     */
    public <C extends Command<Void>> CommandBusBuilder registerVoid(Class<C> type, Consumer<? super C> handler) {
        Objects.requireNonNull(handler, "Handler is required");

        return register(type, command -> {
            handler.accept(command);

            return null;
        });
    }

    /**
     * Adds a wrapper in registration order. The first matching interceptor is outermost.
     */
    public CommandBusBuilder interceptor(CommandInterceptor interceptor) {
        interceptors.add(Objects.requireNonNull(interceptor, "Interceptor is required"));

        return this;
    }

    /**
     * Adds an exact-type validator. Matching validators run in registration order inside interceptors.
     */
    public <C extends Command<?>> CommandBusBuilder validator(Class<C> type, CommandValidator<C> validator) {
        validators.add(CommandValidator.forType(type, validator));

        return this;
    }

    /** Configures one provider shared by direct dispatch and gateways using this bus. */
    public CommandBusBuilder metadataProvider(CommandMetadataProvider provider) {
        if (metadataProvider != null) {
            throw new IllegalStateException("Only one command metadata provider is supported");
        }

        metadataProvider = Objects.requireNonNull(provider, "Metadata provider is required");
        return this;
    }

    /**
     * Captures the registrations. Shared handlers, interceptors and validators must be thread-safe.
     */
    public CommandBus build() {
        return new CommandPipeline(handlers.build(), interceptors, validators, metadataProvider);
    }
}
