package ovh.fahrenheit.commandkit.core;

import java.util.Objects;

/**
 * An execution and its original business result, which may be null for a void command.
 * The replay flag describes this delivery and is independent of the stored receipt.
 *
 * @param <R> the result declared by the command
 * @param receipt server execution metadata
 * @param result original business result
 * @param replayed whether the store served an existing execution
 */
public record CommandExecution<R>(CommandReceipt receipt, R result, boolean replayed) {

    public CommandExecution {
        Objects.requireNonNull(receipt, "Receipt is required");
    }

    public CommandExecution(CommandReceipt receipt, R result) {
        this(receipt, result, false);
    }

    public CommandExecution<R> asReplay() {
        return new CommandExecution<>(receipt, result, true);
    }

    @Override
    public String toString() {
        return "CommandExecution[commandId=" + receipt.commandId().value() + ", replayed=" + replayed + "]";
    }
}
