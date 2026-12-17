package ovh.fahrenheit.commandkit.core;

import java.util.List;
import java.util.Objects;

/**
 * Wraps a command bus in an immutable snapshot of interceptors and validators.
 *
 * <p>The first applicable interceptor is outermost. Validators run in list order
 * inside all interceptors, immediately before dispatch. A validation failure stops
 * execution and propagates through the enclosing interceptors.
 * Selection runs from last to first while building the chain, before any interceptor enters.
 */
public final class CommandPipeline extends ContextualCommandBus {

    private final CommandBus commands;

    private final List<CommandInterceptor> interceptors;

    private final List<CommandValidator<?>> validators;

    private final CommandMetadataProvider metadataProvider;

    public CommandPipeline(CommandBus commands, List<CommandInterceptor> interceptors,
                           List<CommandValidator<?>> validators) {
        this(commands, interceptors, validators, ContextualCommandBus.providerOf(commands));
    }

    CommandPipeline(CommandBus commands, List<CommandInterceptor> interceptors,
                    List<CommandValidator<?>> validators, CommandMetadataProvider metadataProvider) {
        this.metadataProvider = metadataProvider;
        this.commands = Objects.requireNonNull(commands, "Command bus is required");
        this.interceptors = List.copyOf(interceptors);
        this.validators = List.copyOf(validators);

        for (var validator : this.validators) {
            if (validator.commandType() == null) {
                throw new IllegalArgumentException("Bind the validator with CommandValidator.forType");
            }
        }
    }

    @Override
    public CommandAuthorizer authorizer() {
        return commands.authorizer();
    }

    @Override
    protected CommandMetadataProvider metadataProvider() {
        return metadataProvider;
    }

    @Override
    protected <R> R dispatchInContext(Command<R> command) {
        Objects.requireNonNull(command, "Command is required");

        var type = commandType(command);
        var context = CommandContext.current().orElseThrow(
                () -> new IllegalStateException("Command context is required"));

        CommandChain<R> chain = () -> {
            for (var validator : validators) {
                validate(validator, command);
            }

            return forward(commands, command);
        };

        for (int index = interceptors.size() - 1; index >= 0; index--) {
            var interceptor = interceptors.get(index);

            if (interceptor.supports(type) && interceptor.supports(type, context)) {
                var next = chain;

                chain = () -> interceptor.intercept(command, next);
            }
        }

        return chain.proceed();
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private <C extends Command<?>> void validate(CommandValidator<C> validator, Command<?> command) {
        if (validator.commandType() == command.getClass()) {
            validator.validate(validator.commandType().cast(command));
        }
    }

    @SuppressWarnings("unchecked")
    private Class<? extends Command<?>> commandType(Command<?> command) {
        return (Class<? extends Command<?>>) command.getClass();
    }
}
