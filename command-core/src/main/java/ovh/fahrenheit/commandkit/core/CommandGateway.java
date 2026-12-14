package ovh.fahrenheit.commandkit.core;

import java.time.Clock;
import java.util.Objects;
import java.util.function.Supplier;

/** Dispatches unkeyed commands directly and delegates keyed executions to the host store. */
public class CommandGateway {

    private final CommandBus commands;

    private final CommandExecutionStore executions;

    private final Clock clock;

    private final IdempotencyPolicy policy;

    private final IdempotencyScopeResolver scopeResolver;

    private final CommandMetadataProvider metadataProvider;

    private final CommandAuthorizer authorizer;

    public CommandGateway(CommandBus commands) {
        this(commands, null, Clock.systemUTC());
    }

    public CommandGateway(CommandBus commands, CommandExecutionStore executions, Clock clock) {
        this(commands, executions, clock, executions == null ? IdempotencyPolicy.DISABLED : IdempotencyPolicy.OPTIONAL);
    }

    public CommandGateway(CommandBus commands, CommandExecutionStore executions, Clock clock, IdempotencyPolicy policy) {
        this(commands, executions, clock, policy, null);
    }

    /** A non-null resolver requires a store that explicitly supports scoped keys. */
    public CommandGateway(CommandBus commands, CommandExecutionStore executions, Clock clock,
                          IdempotencyPolicy policy, IdempotencyScopeResolver scopeResolver) {
        this(commands, executions, clock, policy, scopeResolver, Extensions.DEFAULT);
    }

    /** Optional host policies. An explicit metadata provider takes precedence over the bus provider. */
    public record Extensions(CommandMetadataProvider metadataProvider, CommandAuthorizer authorizer) {

        private static final Extensions DEFAULT = new Extensions(null, null);
    }

    public CommandGateway(CommandBus commands, CommandAuthorizer authorizer) {
        this(commands, null, Clock.systemUTC(), IdempotencyPolicy.DISABLED, null,
                new Extensions(null, Objects.requireNonNull(authorizer)));
    }

    public CommandGateway(CommandBus commands, CommandExecutionStore executions, Clock clock,
                          IdempotencyPolicy policy, IdempotencyScopeResolver scopeResolver,
                          Extensions extensions) {
        this.metadataProvider = extensions.metadataProvider();
        this.authorizer = extensions.authorizer();
        this.commands = Objects.requireNonNull(commands, "Command bus is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
        this.policy = Objects.requireNonNull(policy, "Idempotency policy is required");
        this.executions = executions;
        this.scopeResolver = scopeResolver;

        if (scopeResolver != null && !(executions instanceof ScopedCommandExecutionStore)) {
            throw new IllegalArgumentException("IdempotencyScopeResolver requires a ScopedCommandExecutionStore");
        }

        if (policy != IdempotencyPolicy.DISABLED && executions == null) {
            throw new IllegalArgumentException("Idempotency policy " + policy + " requires a CommandExecutionStore");
        }
    }

    public <R> CommandExecution<R> execute(CommandSubmission<R> submission) {
        var provider = metadataProvider == null ? ContextualCommandBus.providerOf(commands) : metadataProvider;

        return CommandContext.execute(provider, context -> executeInContext(submission, context));
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private <R> CommandExecution<R> executeInContext(CommandSubmission<R> submission, CommandContext context) {
        CommandContext.authorize(authorizer, submission.command());
        CommandContext.authorize(commands.authorizer(), submission.command());

        var key = submission.idempotencyKey();

        if (key == null && policy == IdempotencyPolicy.REQUIRED) {
            throw new IdempotencyPolicyException("An idempotency key is required");
        }

        if (key != null && policy == IdempotencyPolicy.DISABLED) {
            throw new IdempotencyPolicyException("Idempotency keys are disabled");
        }

        var candidate = new CommandReceipt(context.commandId(), key, submission.type(), clock.instant());

        Supplier<R> handler = () -> ContextualCommandBus.forward(commands, submission.command());

        if (key == null) {
            return new CommandExecution<>(candidate, handler.get());
        }

        if (executions instanceof ScopedCommandExecutionStore scoped) {
            return scoped.executeScoped(resolveScope(), submission, candidate, handler);
        }

        return executions.execute(submission, candidate, handler);
    }

    private IdempotencyScope resolveScope() {
        if (scopeResolver == null) {
            return IdempotencyScope.GLOBAL;
        }

        var scope = scopeResolver.resolve();
        if (scope == null || scope.equals(IdempotencyScope.GLOBAL)) {
            throw new IdempotencyPolicyException("A non-global idempotency scope is required");
        }

        return scope;
    }
}
