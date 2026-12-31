package ovh.fahrenheit.commandkit.core;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The current synchronous command attempt. A replay retains its stored receipt
 * while the store sees a fresh candidate ID through this context.
 *
 * <p>Nested dispatch shares metadata and records the calling attempt as its cause.
 * Returning or throwing restores the previous context. Thread-local state does not
 * follow executor tasks. Pass approved metadata explicitly across thread boundaries.
 *
 * @param commandId non-null server-generated ID of this attempt
 * @param causationId immediate parent command ID, or null at the root
 * @param metadata non-null immutable operation metadata shared by nested calls
 */
public record CommandContext(CommandId commandId, CommandId causationId, CommandMetadata metadata) {

    private static final ThreadLocal<Attempt> CURRENT = new ThreadLocal<>();

    private static final ThreadLocal<CommandMetadata> OPERATION = new ThreadLocal<>();

    public CommandContext {
        Objects.requireNonNull(commandId, "Command ID is required");
        Objects.requireNonNull(metadata, "Command metadata is required");
    }

    public UUID correlationId() {
        return metadata.correlationId();
    }

    /** Empty outside synchronous dispatch or gateway execution. */
    public static Optional<CommandContext> current() {
        var current = CURRENT.get();

        return Optional.ofNullable(current == null ? null : current.context);
    }

    /** Returns the current operation metadata, including outside dispatch in a host scope. */
    public static Optional<CommandMetadata> currentMetadata() {
        var current = CURRENT.get();

        return Optional.ofNullable(current == null ? OPERATION.get() : current.context.metadata());
    }

    /**
     * Supplies host metadata for root commands in the callback. Nested commands
     * inherit the current operation and cannot replace its metadata.
     *
     * @param <T> callback result type
     * @param metadata non-null host metadata
     * @param action non-null synchronous callback
     * @return the callback result, including null
     */
    public static <T> T withMetadata(CommandMetadata metadata, Supplier<T> action) {
        Objects.requireNonNull(metadata, "Command metadata is required");

        if (currentMetadata().isPresent()) {
            throw new IllegalStateException("Cannot replace active command metadata");
        }

        OPERATION.set(metadata);
        try {
            return action.get();
        } finally {
            OPERATION.remove();
        }
    }

    /** Reuse a successful check only for the same policy and command in this attempt. */
    public static void authorizeOnce(CommandAuthorizer authorizer, Command<?> command) {
        var attempt = CURRENT.get();

        if (attempt == null) {
            authorizer.authorize(command);

            return;
        }

        if (attempt.authorizer != authorizer || attempt.authorizedCommand != command) {
            authorizer.authorize(command);
            attempt.authorizer = authorizer;
            attempt.authorizedCommand = command;
        }
    }

    static <R> R forward(CommandBus bus, Command<R> command) {
        var attempt = CURRENT.get();
        if (attempt == null) {
            return bus.dispatch(command);
        }

        // Cross the public proxy boundary without turning routing into a child command.
        var previous = attempt.forwarded;
        attempt.forwarded = command;
        try {
            return bus.dispatch(command);
        } finally {
            attempt.forwarded = previous;
        }
    }

    static <R> R dispatch(Command<R> command, CommandMetadataProvider provider, Supplier<R> action) {
        var attempt = CURRENT.get();
        if (attempt == null || command == null || attempt.forwarded != command) {
            return execute(provider, context -> action.get());
        }

        // Hide the handoff during nested dispatch, then restore it for a possible proxy retry.
        attempt.forwarded = null;
        try {
            return action.get();
        } finally {
            attempt.forwarded = command;
        }
    }

    static <T> T execute(CommandMetadataProvider provider, Function<CommandContext, T> action) {
        var parent = CURRENT.get();
        var metadata = parent == null
                ? CommandMetadata.forRoot(OPERATION.get(), provider)
                : parent.context.metadata();

        var context = new CommandContext(CommandId.random(), parent == null ? null : parent.context.commandId(), metadata);

        CURRENT.set(new Attempt(context));
        try {
            return action.apply(context);
        } finally {
            if (parent == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(parent);
            }
        }
    }

    private static final class Attempt {

        private final CommandContext context;

        private Command<?> forwarded;

        private CommandAuthorizer authorizer;

        private Command<?> authorizedCommand;

        private Attempt(CommandContext context) {
            this.context = context;
        }
    }
}
