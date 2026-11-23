package ovh.fahrenheit.commandkit.core;

import java.time.Clock;

/**
 * Submits commands through an execution store that controls whether handlers run.
 *
 * <p>A fresh execution identity and acceptance time are proposed for each submission;
 * the store returns the original receipt when the submission is a replay.
 *
 * @param <R> the business result returned by the command bus and persisted by the store
 */
public class IdempotentCommandGateway<R> {

    private final CommandBus commands;

    private final CommandExecutionStore<R> executions;

    private final Clock clock;

    public IdempotentCommandGateway(CommandBus commands, CommandExecutionStore<R> executions, Clock clock) {
        this.commands = commands;
        this.executions = executions;
        this.clock = clock;
    }

    public CommandReceipt submit(CommandSubmission<R> submission) {
        var candidate = new CommandReceipt(CommandId.random(), submission.idempotencyKey(),
                submission.type(), clock.instant());

        return executions.execute(submission, candidate, () -> commands.dispatch(submission.command()));
    }
}
