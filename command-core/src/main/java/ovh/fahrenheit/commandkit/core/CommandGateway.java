package ovh.fahrenheit.commandkit.core;

import java.time.Clock;
import java.util.Objects;

/** Dispatches unkeyed commands directly and delegates keyed executions to the host store. */
public class CommandGateway {

    private final CommandBus commands;

    private final CommandExecutionStore executions;

    private final Clock clock;

    private final IdempotencyPolicy policy;

    public CommandGateway(CommandBus commands) {
        this(commands, null, Clock.systemUTC());
    }

    public CommandGateway(CommandBus commands, CommandExecutionStore executions, Clock clock) {
        this(commands, executions, clock, executions == null ? IdempotencyPolicy.DISABLED : IdempotencyPolicy.OPTIONAL);
    }

    public CommandGateway(CommandBus commands, CommandExecutionStore executions, Clock clock, IdempotencyPolicy policy) {
        this.commands = Objects.requireNonNull(commands, "Command bus is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
        this.policy = Objects.requireNonNull(policy, "Idempotency policy is required");
        this.executions = executions;

        if (policy != IdempotencyPolicy.DISABLED && executions == null) {
            throw new IllegalArgumentException("Idempotency policy " + policy + " requires a CommandExecutionStore");
        }
    }

    public <R> CommandExecution<R> execute(CommandSubmission<R> submission) {
        var key = submission.idempotencyKey();

        if (key == null && policy == IdempotencyPolicy.REQUIRED) {
            throw new IdempotencyPolicyException("An idempotency key is required");
        }

        if (key != null && policy == IdempotencyPolicy.DISABLED) {
            throw new IdempotencyPolicyException("Idempotency keys are disabled");
        }

        var candidate = new CommandReceipt(CommandId.random(), key, submission.type(), clock.instant());

        if (key == null) {
            return new CommandExecution<>(candidate, commands.dispatch(submission.command()));
        }

        return executions.execute(submission, candidate, () -> commands.dispatch(submission.command()));
    }
}
