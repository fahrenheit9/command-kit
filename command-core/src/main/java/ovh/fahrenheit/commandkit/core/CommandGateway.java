package ovh.fahrenheit.commandkit.core;

import ovh.fahrenheit.commandkit.core.CommandObservation.Failure;
import ovh.fahrenheit.commandkit.core.CommandObservation.Stage;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** Dispatches unkeyed commands directly and delegates keyed executions to the host store. */
public class CommandGateway {

    private final List<CommandObserver> observers;

    private final CommandFailureClassifier classifier;

    private final CommandAuditExtractor extractor;

    private final CommandBus commands;

    private final CommandExecutionStore executions;

    private final Clock clock;

    private final IdempotencyPolicy policy;

    private final IdempotencyScopeResolver scopeResolver;

    private final CommandMetadataProvider metadataProvider;

    private final CommandAuthorizer authorizer;

    public CommandGateway(CommandBus commands) {
        this(commands, CommandAuthorizer.PERMIT_ALL);
    }

    public CommandGateway(CommandBus commands, CommandAuthorizer authorizer) {
        this(commands, authorizer, null, Clock.systemUTC(), IdempotencyPolicy.DISABLED, null, null);
    }

    /**
     * Keyed execution requires an explicit access policy, including for replay.
     *
     * @deprecated Since 0.7.0, scheduled for removal in 0.8.0. Use {@link #builder(CommandBus)}.
     *             Set authorizer, executionStore and clock.
     */
    @Deprecated(since = "0.7.0", forRemoval = true)
    public CommandGateway(CommandBus commands, CommandAuthorizer authorizer, CommandExecutionStore executions,
                          Clock clock) {
        this(commands, authorizer, executions, clock, IdempotencyPolicy.OPTIONAL, null, null);
    }

    /**
     * Configures the key policy and optional scope. A null resolver selects global scope.
     * A null store is allowed only with disabled idempotency and no resolver.
     *
     * @deprecated Since 0.7.0, scheduled for removal in 0.8.0. Use {@link #builder(CommandBus)}.
     *             Set authorizer, executionStore, clock and idempotencyPolicy. Set scopeResolver when present.
     */
    @Deprecated(since = "0.7.0", forRemoval = true)
    public CommandGateway(CommandBus commands, CommandAuthorizer authorizer, CommandExecutionStore executions,
                          Clock clock, IdempotencyPolicy policy, IdempotencyScopeResolver scopeResolver) {
        this(commands, authorizer, executions, clock, policy, scopeResolver, null);
    }

    /**
     * A null metadata provider falls back to the bus provider, if present.
     * A null resolver selects global scope. A null store requires disabled
     * idempotency and no resolver.
     *
     * @deprecated Since 0.7.0, scheduled for removal in 0.8.0. Use {@link #builder(CommandBus)}.
     *             Set the execution options and use metadataProvider to override bus metadata.
     */
    @Deprecated(since = "0.7.0", forRemoval = true)
    public CommandGateway(CommandBus commands, CommandAuthorizer authorizer, CommandExecutionStore executions,
                          Clock clock, IdempotencyPolicy policy, IdempotencyScopeResolver scopeResolver,
                          CommandMetadataProvider metadataProvider) {
        this(commands, authorizer, executions, clock, policy, scopeResolver, metadataProvider,
                List.of(), CommandFailureClassifier.DEFAULT, CommandAuditExtractor.NONE);
    }

    /** Starts a local UTC gateway. Enabling keyed execution requires an explicit authorizer. */
    public static Builder builder(CommandBus commands) {
        return new Builder(commands);
    }

    /**
     * Replaces observers in notification order and sets the failure classifier.
     *
     * @deprecated Since 0.7.0, scheduled for removal in 0.8.0. Use {@link #builder(CommandBus)}.
     *             Register each observer in order and set failureClassifier.
     */
    @Deprecated(since = "0.7.0", forRemoval = true)
    public CommandGateway withObservers(List<CommandObserver> observers, CommandFailureClassifier classifier) {
        return withObservers(observers, classifier, CommandAuditExtractor.NONE);
    }

    /**
     * Shares the extracted attributes with every supplied observer.
     *
     * @deprecated Since 0.7.0, scheduled for removal in 0.8.0. Use {@link #builder(CommandBus)}.
     *             Register each observer in order and set failureClassifier and auditExtractor.
     */
    @Deprecated(since = "0.7.0", forRemoval = true)
    public CommandGateway withObservers(List<CommandObserver> observers, CommandFailureClassifier classifier,
                                        CommandAuditExtractor extractor) {
        return new CommandGateway(commands, authorizer, executions, clock, policy, scopeResolver, metadataProvider,
                observers, classifier, extractor);
    }

    /**
     * Replaces observers and uses the default failure categories.
     *
     * @deprecated Since 0.7.0, scheduled for removal in 0.8.0. Use {@link #builder(CommandBus)}.
     *             Register each observer in order before building.
     */
    @Deprecated(since = "0.7.0", forRemoval = true)
    public CommandGateway withObservers(CommandObserver... observers) {
        return withObservers(List.of(observers), CommandFailureClassifier.DEFAULT);
    }

    /** Returns the effective key policy, including the default chosen for this store. */
    public IdempotencyPolicy idempotencyPolicy() {
        return policy;
    }

    /**
     * Opens a synchronous attempt and authorizes before applying key policy or looking up a replay.
     * An unkeyed call dispatches directly without a store transaction. For a key, the host store
     * controls the transaction and invokes dispatch only on a new reservation. Replays bypass
     * interceptors, validation and the handler. A successful return can still precede outer commit.
     * Authorization, store and dispatch failures propagate to the caller.
     *
     * @param <R> business result type
     * @param submission non-null command submission, including comparison data for keyed calls
     * @return a non-null execution with a possibly null result. Replays preserve both
     *         the original receipt and the result.
     * @throws IdempotencyPolicyException if a required key is absent or keys are disabled and one is supplied
     * @throws IdempotencyConflictException if the reserved key identifies different input
     * @throws IllegalStateException if the configured resolver cannot supply a valid non-global scope
     * @see CommandExecutionStore
     * @see <a href="https://github.com/fahrenheit9/command-kit/blob/main/docs/adr/0010-authorization-before-replay.md">Authorization before replay</a>
     */
    public <R> CommandExecution<R> execute(CommandSubmission<R> submission) {
        var provider = metadataProvider == null ? ContextualCommandBus.providerOf(commands) : metadataProvider;

        return CommandContext.execute(provider, context -> executeInContext(submission, context));
    }

    /**
     * Builds immutable gateways and snapshots observers in registration order.
     * Omit optional settings. All setters reject null.
     */
    public static final class Builder {

        private final CommandBus commands;

        private final List<CommandObserver> observers = new ArrayList<>();

        private CommandAuthorizer authorizer;

        private CommandExecutionStore executionStore;

        private Clock clock = Clock.systemUTC();

        private IdempotencyPolicy idempotencyPolicy;

        private IdempotencyScopeResolver scopeResolver;

        private CommandMetadataProvider metadataProvider;

        private CommandFailureClassifier failureClassifier = CommandFailureClassifier.DEFAULT;

        private CommandAuditExtractor auditExtractor = CommandAuditExtractor.NONE;

        private Builder(CommandBus commands) {
            this.commands = Objects.requireNonNull(commands, "Command bus is required");
        }

        public Builder authorizer(CommandAuthorizer authorizer) {
            this.authorizer = Objects.requireNonNull(authorizer, "authorizer");

            return this;
        }

        public Builder executionStore(CommandExecutionStore executionStore) {
            this.executionStore = Objects.requireNonNull(executionStore, "executionStore");

            return this;
        }

        public Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");

            return this;
        }

        public Builder idempotencyPolicy(IdempotencyPolicy idempotencyPolicy) {
            this.idempotencyPolicy = Objects.requireNonNull(idempotencyPolicy, "idempotencyPolicy");

            return this;
        }

        public Builder scopeResolver(IdempotencyScopeResolver scopeResolver) {
            this.scopeResolver = Objects.requireNonNull(scopeResolver, "scopeResolver");

            return this;
        }

        public Builder metadataProvider(CommandMetadataProvider metadataProvider) {
            this.metadataProvider = Objects.requireNonNull(metadataProvider, "metadataProvider");

            return this;
        }

        public Builder failureClassifier(CommandFailureClassifier failureClassifier) {
            this.failureClassifier = Objects.requireNonNull(failureClassifier, "failureClassifier");

            return this;
        }

        public Builder auditExtractor(CommandAuditExtractor auditExtractor) {
            this.auditExtractor = Objects.requireNonNull(auditExtractor, "auditExtractor");

            return this;
        }

        public Builder observer(CommandObserver observer) {
            observers.add(Objects.requireNonNull(observer, "observer"));

            return this;
        }

        public CommandGateway build() {
            var policy = idempotencyPolicy;
            if (policy == null) {
                policy = executionStore == null ? IdempotencyPolicy.DISABLED : IdempotencyPolicy.OPTIONAL;
            }

            if (executionStore != null && policy != IdempotencyPolicy.DISABLED && authorizer == null) {
                throw new IllegalStateException("Keyed execution requires an explicit CommandAuthorizer");
            }

            var access = authorizer == null ? CommandAuthorizer.PERMIT_ALL : authorizer;

            return new CommandGateway(commands, access, executionStore, clock, policy, scopeResolver,
                    metadataProvider, observers, failureClassifier, auditExtractor);
        }
    }

    private CommandGateway(CommandBus commands, CommandAuthorizer authorizer, CommandExecutionStore executions,
                          Clock clock, IdempotencyPolicy policy, IdempotencyScopeResolver scopeResolver,
                          CommandMetadataProvider metadataProvider, List<CommandObserver> observers,
                          CommandFailureClassifier classifier, CommandAuditExtractor extractor) {
        this.extractor = Objects.requireNonNull(extractor, "Audit extractor is required");
        this.observers = List.copyOf(observers);
        this.classifier = Objects.requireNonNull(classifier, "Failure classifier is required");
        this.metadataProvider = metadataProvider;
        this.authorizer = Objects.requireNonNull(authorizer, "Command authorizer is required");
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

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private <R> CommandExecution<R> executeInContext(CommandSubmission<R> submission, CommandContext context) {
        if (observers.isEmpty()) {
            authorizer.authorize(submission.command());

            return route(submission, context, Map.of());
        }

        var type = submission.command().getClass();
        Map<String, String> attributes = Map.of();
        CommandExecution<R> execution;
        var fallback = Failure.AUTHORIZATION;
        try {
            publish(Stage.SUBMITTED, type, context, null, null, attributes);
            authorizer.authorize(submission.command());
            fallback = Failure.INFRASTRUCTURE;
            attributes = auditAttributes(submission.command());
            execution = route(submission, context, attributes);
        } catch (RuntimeException cause) {
            publish(Stage.FAILED, type, context, null, classify(cause, fallback), attributes);

            throw cause;
        } catch (Error error) {
            // Close observers' synchronous scopes even when the bus throws an Error.
            publish(Stage.FAILED, type, context, null, Failure.INFRASTRUCTURE, attributes);

            throw error;
        }

        var stage = execution.replayed() ? Stage.REPLAYED : Stage.RETURNED;
        publish(stage, type, context, execution.receipt().commandId(), null, attributes);

        return execution;
    }

    private Map<String, String> auditAttributes(Command<?> command) {
        try {
            return Map.copyOf(extractor.extract(command));
        } catch (RuntimeException ignored) {
            // Discard the whole selection on failure, including null maps, keys or values.
            return Map.of();
        }
    }

    private <R> CommandExecution<R> route(CommandSubmission<R> submission, CommandContext context,
                                          Map<String, String> attributes) {
        var key = submission.idempotencyKey();

        if (key == null && policy == IdempotencyPolicy.REQUIRED) {
            throw new IdempotencyPolicyException("An idempotency key is required");
        }

        if (key != null && policy == IdempotencyPolicy.DISABLED) {
            throw new IdempotencyPolicyException("Idempotency keys are disabled");
        }

        var candidate = new CommandReceipt(context.commandId(), key, submission.type(), clock.instant());

        Supplier<R> handler = () -> {
            if (!observers.isEmpty()) {
                publish(Stage.DISPATCHING, submission.command().getClass(), context, null, null, attributes);
            }

            return ContextualCommandBus.forward(commands, submission.command());
        };

        if (key == null) {
            return new CommandExecution<>(candidate, handler.get());
        }

        if (executions instanceof ScopedCommandExecutionStore scoped) {
            return scoped.executeScoped(resolveScope(), submission, candidate, handler);
        }

        return executions.execute(submission, candidate, handler);
    }

    private void publish(Stage stage, Class<?> type, CommandContext context, CommandId executionId, Failure failure,
                         Map<String, String> attributes) {
        var event = new CommandObservation(stage, type, context.commandId(), context.correlationId(),
                executionId, failure, attributes);
        for (var observer : observers) {
            try {
                observer.observe(event);
            } catch (RuntimeException ignored) {
                // A diagnostic callback must not change the result or hide the original failure.
            }
        }
    }

    private Failure classify(RuntimeException cause, Failure fallback) {
        if (cause instanceof SecurityException) {
            fallback = Failure.AUTHORIZATION;
        } else if (cause instanceof BusinessFailure) {
            if (fallback != Failure.AUTHORIZATION) {
                fallback = Failure.BUSINESS;
            }
        } else if (cause instanceof CommandValidationException || cause instanceof IdempotencyPolicyException) {
            fallback = Failure.VALIDATION;
        } else if (cause instanceof CommandHandlerNotFoundException) {
            fallback = Failure.MISSING_HANDLER;
        } else if (cause instanceof IdempotencyConflictException) {
            fallback = Failure.CONFLICT;
        }

        try {
            return Objects.requireNonNullElse(classifier.classify(cause, fallback), fallback);
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private IdempotencyScope resolveScope() {
        if (scopeResolver == null) {
            return IdempotencyScope.GLOBAL;
        }

        IdempotencyScope scope;
        try {
            scope = scopeResolver.resolve();
        } catch (IdempotencyPolicyException failure) {
            throw new IllegalStateException("Invalid host idempotency scope", failure);
        }

        if (scope == null || scope.equals(IdempotencyScope.GLOBAL)) {
            throw new IllegalStateException("A non-global idempotency scope is required");
        }

        return scope;
    }
}
